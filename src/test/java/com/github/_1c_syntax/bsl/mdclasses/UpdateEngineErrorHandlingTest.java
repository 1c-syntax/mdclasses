/*
 * This file is a part of MDClasses.
 *
 * Copyright (c) 2019 - 2026
 * Tymko Oleg <olegtymko@yandex.ru>, Maximov Valery <maximovvalery@gmail.com> and contributors
 *
 * SPDX-License-Identifier: LGPL-3.0-or-later
 *
 * MDClasses is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3.0 of the License, or (at your option) any later version.
 *
 * MDClasses is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with MDClasses.
 */
package com.github._1c_syntax.bsl.mdclasses;

import com.github._1c_syntax.bsl.mdo.Catalog;
import com.github._1c_syntax.bsl.mdo.Language;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Контракт ошибок обновления в {@link UpdateEngine}: сбой возвращается
 * ошибкой в отчёте, а не пробрасывается исключением наружу; модель и
 * маркеры при этом сохраняются, повтор обновление возможен.
 * Кейсы: (1) битый файл состава ({@code Configuration.xml} /
 * {@code Configuration.mdo}) — обновление (в том числе с явным списком
 * файлов объектов) возвращает ошибку в отчёте с нетронутой моделью;
 * (2) дескриптор объекта исчез и заголовок конфигурации изменён — сбой
 * перечитывания репортится, маркер файла остаётся подвешенным; повторное
 * обновление резолвит владельца исчезнувшего дескриптора по прежнему
 * маппингу и повторно репортит сбой; (3) дескриптор контейнера заменён
 * дескриптором другого вида (в обе стороны) — проверка вида отклоняет
 * заголовок до фазы публикации: дети чужого состава не устанавливаются,
 * модель нетронута, маркер файла сохранён (повтор возможен).
 * Мутации ФС — только на копиях фикстур в {@code @TempDir}.
 */
class UpdateEngineErrorHandlingTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");
  private static final Path EDT_CONFIGURATION_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "mdclasses", "configuration");
  private static final Path EXT_FIXTURE =
    Path.of("src", "test", "resources", "solutions", "sol1", "Расширение1");

  private static final MdoReference CATALOG_REF = MdoReference.create(MDOType.CATALOG, "Справочник1");
  private static final MdoReference LANGUAGE_REF = MdoReference.create(MDOType.LANGUAGE, "Русский");

  @Test
  void updateReportsErrorInsteadOfThrowingWhenCompositionMalformed(@TempDir Path tempDir) throws IOException {
    // given: Designer-конфигурация, файл состава испорчен (незакрытый XML)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());
    var oldCatalog = findCatalog(configuration);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    var objectMarkerBefore = configuration.getSourceState().markerOf(objectFile);
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, "<MetaDataObject>\n\t<Configuration>\n\t\t<Name>Незакрытый");

    // when: update() — чтение состава завершается разбором битого файла
    var report = configuration.update();

    // then: ошибка в отчёте, а не исключение; изменений нет; модель нетронута
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(compositionFile);
      assertThat(error.message()).contains("Не удалось прочитать состав контейнера");
    });
    assertThat(configuration.getChildren()).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      assertThat(configuration.getChildren().get(i)).isSameAs(childrenBefore.get(i));
    }
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
    assertThat(configuration.getSourceState().markerOf(objectFile)).isEqualTo(objectMarkerBefore);
  }

  @Test
  void updateReportsErrorWhenEdtCompositionMalformed(@TempDir Path tempDir) throws IOException {
    // given: EDT-конфигурация, файл состава .mdo испорчен
    var root = tempDir.resolve("configuration");
    PathUtils.copyDirectory(EDT_CONFIGURATION_FIXTURE, root);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());
    var compositionFile = root.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
    Files.writeString(compositionFile, "<mdclass:Configuration><commonModules>unclosed");

    // when: update() — чтение состава .mdo завершается ошибкой разбора
    var report = configuration.update();

    // then: ошибка в отчёте; модель нетронута
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(compositionFile);
      assertThat(error.message()).contains("Не удалось прочитать состав контейнера");
    });
    assertThat(configuration.getChildren()).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      assertThat(configuration.getChildren().get(i)).isSameAs(childrenBefore.get(i));
    }
  }

  @Test
  void updateWithExplicitPathsReportsErrorWhenCompositionMalformed(@TempDir Path tempDir) throws IOException {
    // given: битый файл состава; в явном списке — только файл объекта
    // (перечитывание состава не перехвачено захватом дерева, но читается
    // напрямую при построении свежего порядка)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, "<MetaDataObject>\n\t<Configuration>\n\t\t<Name>Незакрытый");
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");

    // when: явный список с файлом объекта
    var report = configuration.update(List.of(objectFile));

    // then: ошибка в отчёте; модель нетронута
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("Не удалось прочитать состав контейнера"));
    assertThat(configuration.getChildren()).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      assertThat(configuration.getChildren().get(i)).isSameAs(childrenBefore.get(i));
    }
  }

  @Test
  void updateRetryReportsReloadFailureAgainWhileDescriptorMissing(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    var markerBefore = configuration.getSourceState().markerOf(objectFile);
    assertThat(markerBefore).isNotNull();

    // when (1): дескриптор объекта исчез + изменён заголовок конфигурации —
    // владелец исчезнувшего файла резолвится по прежнему маппингу,
    // перечитывание завершается ошибкой, маркер подвешен
    Files.delete(objectFile);
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Name>Конфигурация</Name>", "<Name>НоваяКонфигурация</Name>"));
    var firstReport = configuration.update();
    assertThat(firstReport.hasErrors()).isTrue();
    assertThat(firstReport.getErrors()).anySatisfy(error -> {
      assertThat(error.mdoReference()).isEqualTo(CATALOG_REF);
      assertThat(error.message()).contains("Не удалось перечитать объект");
    });
    assertThat(configuration.getSourceState().markerOf(objectFile)).isEqualTo(markerBefore);

    // when (2): повторное обновление — дескриптор по-прежнему отсутствует
    var retryReport = configuration.update();

    // then: сбой перечитывания зарепорчен ПОВТОРНО (не забыт): владелец
    // перенесён для подвешенного маркера, резолвится по прежнему маппингу,
    // маркер остаётся подвешенным, объект — старый экземпляр
    assertThat(retryReport.hasErrors()).isTrue();
    assertThat(retryReport.getErrors()).anySatisfy(error -> {
      assertThat(error.mdoReference()).isEqualTo(CATALOG_REF);
      assertThat(error.message()).contains("Не удалось перечитать объект");
    });
    assertThat(configuration.getSourceState().markerOf(objectFile)).isEqualTo(markerBefore);
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
  }

  @Test
  void updateRefusesKindMismatchWithoutPublishingChildren(@TempDir Path tempDir) throws IOException {
    // given: отслеживаемая Designer-конфигурация; её дескриптор по тому же
    // пути заменён валидным дескриптором расширения Designer (маркер
    // ConfigurationExtensionPurpose): проверка формата проходит, полное
    // чтение возвращает расширение
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());
    var oldCatalog = findCatalog(configuration);
    var compositionFile = root.resolve("Configuration.xml");
    var compositionMarkerBefore = configuration.getSourceState().markerOf(compositionFile);
    var extensionDescriptor = Path.of(
      "src", "test", "resources", "ext", "designer", "mdclasses_ext", "src", "cf", "Configuration.xml");
    Files.copy(extensionDescriptor, compositionFile, StandardCopyOption.REPLACE_EXISTING);

    // when: update() — проверка типа отклоняет заголовок другого вида
    var report = configuration.update();

    // then: ошибка в отчёте; дети чужого состава НЕ опубликованы под
    // идентичностью старого контейнера; модель нетронута, изменения не
    // репортятся (ранний выход до фазы публикации), маркер файла состава
    // сохранён — повторный update() возможен
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors())
      .anySatisfy(error -> {
        assertThat(error.path()).isEqualTo(compositionFile);
        assertThat(error.message()).contains("другого типа");
      });
    assertThat(configuration.getChildren()).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      assertThat(configuration.getChildren().get(i)).isSameAs(childrenBefore.get(i));
    }
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
    assertThat(configuration.getSourceState().markerOf(compositionFile)).isEqualTo(compositionMarkerBefore);
  }

  @Test
  void updateRefusesReverseKindMismatchWithoutPublishingChildren(@TempDir Path tempDir) throws IOException {
    // given: отслеживаемое EDT-расширение; его дескриптор заменён валидным
    // дескриптором базовой конфигурации EDT (без xsi:type расширения):
    // полное чтение возвращает Configuration вместо ConfigurationExtension
    var root = copyExtensionFixture(tempDir);
    var ext = (ConfigurationExtension) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(ext.getChildren());
    var oldLanguage = (Language) ext.findChild(LANGUAGE_REF).orElseThrow();
    var compositionFile = root.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
    var baseDescriptor = EDT_CONFIGURATION_FIXTURE
      .resolve("src").resolve("Configuration").resolve("Configuration.mdo");
    Files.copy(baseDescriptor, compositionFile, StandardCopyOption.REPLACE_EXISTING);

    // when: update() — проверка типа отклоняет заголовок другого вида
    var report = ext.update();

    // then: ошибка в отчёте; дети чужого состава не опубликованы; модель
    // нетронута (идентичность детей и языка сохранена)
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors())
      .anySatisfy(error -> {
        assertThat(error.path()).isEqualTo(compositionFile);
        assertThat(error.message()).contains("другого типа");
      });
    assertThat(ext.getChildren()).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      assertThat(ext.getChildren().get(i)).isSameAs(childrenBefore.get(i));
    }
    assertThat(ext.findChild(LANGUAGE_REF)).containsSame(oldLanguage);
  }

  private static Path copyExtensionFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("ext");
    PathUtils.copyDirectory(EXT_FIXTURE, root);
    return root;
  }

  private static Path copyDesignerFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("cf");
    PathUtils.copyDirectory(DESIGNER_CF_FIXTURE, root);
    return root;
  }

  private static Catalog findCatalog(Configuration configuration) {
    return configuration.getCatalogs().stream()
      .filter(catalog -> "Справочник1".equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }
}
