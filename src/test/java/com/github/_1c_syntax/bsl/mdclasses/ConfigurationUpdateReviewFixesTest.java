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
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Кейсы обхода замечаний ревью PR #761 для {@link UpdateEngine}:
 * (1) добавленный файл модуля обнаруживается обходом дерева и резолвится
 * владельцем по свежему составу (явный список и детект по маркерам);
 * (2) маркеры файлов с упавшим перечитыванием подвешены (прежний маркер
 * сохраняется): восстановление файла триггерит перечитывание;
 * (3) владелец исчезнувшего файла резолвится по прежнему маппингу — объект
 * в составе завершает перечитывание ошибкой, а не молчаливым переиспользованием;
 * (4) явное обновление файла конфигурации не публикует маркеры неповерхших
 * объектов; (5) модули контейнера (без владельца в маппинге состава) обновляются
 * перечитыванием конфигурации при изменении их файлов;
 * (6) расхождение live-детекта формата с зафиксированным — критическая ошибка.
 * Мутации ФС — только на копиях фикстур в {@code @TempDir}.
 */
class ConfigurationUpdateReviewFixesTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");
  private static final Path EDT_CONFIGURATION_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "mdclasses", "configuration");

  private static final MdoReference CATALOG_REF = MdoReference.create(MDOType.CATALOG, "Справочник1");
  private static final MdoReference CONFIGURATION_REF = MdoReference.create(MDOType.CONFIGURATION, "Конфигурация");

  // ==================== добавленные файлы: обход дерева и свежий маппинг ====================

  @Test
  void updateDetectsAddedObjectModuleFileByTreeWalk(@TempDir Path tempDir) throws IOException {
    // given: новый файл модуля в Ext каталога — ни один захваченный файл
    // и состав не меняются
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var newModule = root.resolve("Catalogs").resolve("Справочник1").resolve("Ext").resolve("ObjectModule.bsl");
    Files.writeString(newModule, "// Новый модуль объекта\n");

    // when: update() БЕЗ аргументов — файл без маркера обнаруживается обходом дерева
    var report = configuration.update();

    // then: RELOADED владельца, модули свежие (.bsl приоритетнее .bin), ошибок нет
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(CATALOG_REF, UpdateReport.Kind.RELOADED));
    var freshCatalog = findCatalog(configuration);
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.getModules())
      .anyMatch(module -> module.getUri().toString().endsWith("ObjectModule.bsl"));

    // и: новый файл получил маркер и маппинг «файл → владелец»
    assertThat(configuration.getSourceState().isCurrent(newModule)).isTrue();
    assertThat(configuration.getSourceState().ownerOf(newModule)).contains(CATALOG_REF);
  }

  @Test
  void updateWithExplicitAddedModulePathResolvesOwnerByFreshComposition(@TempDir Path tempDir) throws IOException {
    // given: файл модуля, не захваченный при чтении (в маппинге состава отсутствует)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var newModule = root.resolve("Catalogs").resolve("Справочник1").resolve("Ext").resolve("ObjectModule.bsl");
    Files.writeString(newModule, "// Новый модуль объекта\n");

    // when: явный список с неизвестным путём — полное перечитывание,
    // владелец резолвится по свежему маппингу
    var report = configuration.update(List.of(newModule));

    // then: путь сохранён в изменённых, владелец перечитан — RELOADED без ошибок
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(CATALOG_REF, UpdateReport.Kind.RELOADED));
    assertThat(findCatalog(configuration)).isNotSameAs(oldCatalog);
  }

  // ==================== подвешенные маркеры при упавшем перечитывании ====================

  @Test
  void updateKeepsSuspendedMarkerWhenReloadFailed(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    var markerBefore = configuration.getSourceState().markerOf(objectFile);
    assertThat(markerBefore).isNotNull();

    // when: битый XML объекта — перечитывание завершается ошибкой
    Files.writeString(objectFile, "<MetaDataObject>\n\t<Catalog>\n\t\t<Name>Справочник1</Name>");
    var report = configuration.update();

    // then: ошибка в отчёте; маркер ПОДВЕШЕН (прежний), а не продвинут до битого
    // файла: публикация свежего маркера поглотила бы изменение
    assertThat(report.hasErrors()).isTrue();
    assertThat(configuration.getSourceState().markerOf(objectFile)).isEqualTo(markerBefore);
  }

  @Test
  void updateAfterDescriptorRestorationTriggersReload(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    var originalText = Files.readString(objectFile);
    var markerBefore = configuration.getSourceState().markerOf(objectFile);

    // when (1): дескриптор каталога исчез, запись в составе сохранена —
    // перечитывание падает с ошибкой, маркер подвешен
    Files.delete(objectFile);
    var failedReport = configuration.update();

    assertThat(failedReport.hasErrors()).isTrue();
    assertThat(failedReport.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("Не удалось перечитать объект"));
    assertThat(configuration.getSourceState().markerOf(objectFile)).isEqualTo(markerBefore);

    // when (2): файл восстановлен — подвешенный маркер расходится с диском,
    // обновление детектит файл и перечитывает объект
    Files.writeString(objectFile, originalText);
    var report = configuration.update();

    // then: RELOADED без ошибок, маркер свежий
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(CATALOG_REF, UpdateReport.Kind.RELOADED));
    assertThat(configuration.getSourceState().isCurrent(objectFile)).isTrue();
  }

  @Test
  void updateWithDeletedDescriptorAndChangedHeaderReportsReloadError(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");

    // when: дескриптор каталога исчез + изменён заголовок конфигурации
    Files.delete(objectFile);
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Name>Конфигурация</Name>", "<Name>НоваяКонфигурация</Name>"));
    var report = configuration.update();

    // then: владелец исчезнувшего файла резолвится по прежнему маппингу
    // (свежий обход видит только существующие файлы), объект в составе —
    // перечитывание завершается ошибкой, а не молчаливым переиспользованием
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.mdoReference()).isEqualTo(CATALOG_REF);
      assertThat(error.message()).contains("Не удалось перечитать объект");
    });

    // и: модель нетронута — дети те же экземпляры (старый каталог сохранён)
    assertThat(configuration.getChildren()).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      assertThat(configuration.getChildren().get(i)).isSameAs(childrenBefore.get(i));
    }
  }

  @Test
  void updateKeepsMarkersForUnreloadedObjectOnExplicitCompositionUpdate(@TempDir Path tempDir) throws IOException {
    // given: изменены каталог и заголовок конфигурации, но в явном списке
    // только файл конфигурации
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    assertThat(oldCatalog.isHierarchical()).isFalse();
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Name>Конфигурация</Name>", "<Name>НоваяКонфигурация</Name>"));
    var objectMarkerBefore = configuration.getSourceState().markerOf(objectFile);

    // when (1): явное обновление только файла конфигурации — каталог
    // не перечитывается (экземпляр переиспользован)
    var firstReport = configuration.update(List.of(compositionFile));

    // then: заголовок свежий, каталог — СТАРЫЙ экземпляр; маркер файла каталога
    // ПОДВЕШЕН (прежний): публикация свежего маркера заблокировала бы обнаружение
    // правки при следующем автоматическом update()
    assertThat(firstReport.hasErrors()).isFalse();
    assertThat(configuration.getName()).isEqualTo("НоваяКонфигурация");
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
    assertThat(findCatalog(configuration).isHierarchical()).isFalse();
    assertThat(configuration.getSourceState().markerOf(objectFile)).isEqualTo(objectMarkerBefore);

    // when (2): автоматическое обновление — подвешенный маркер расходится с диском
    var secondReport = configuration.update();

    // then: правка каталога обнаружена и применена
    assertThat(secondReport.hasErrors()).isFalse();
    assertThat(secondReport.getChanges()).contains(
      new UpdateReport.Change(CATALOG_REF, UpdateReport.Kind.RELOADED));
    var freshCatalog = findCatalog(configuration);
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.isHierarchical()).isTrue();
  }

  // ==================== модули контейнера ====================

  @Test
  void updateRefreshesContainerModulesOnContainerModuleFileChange(@TempDir Path tempDir) throws IOException {
    // given: модули контейнера не принадлежат дочернему объекту в маппинге
    // состава — список модулей обновляется только перечитыванием конфигурации
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    assertThat(configuration.getModules()).isNotEmpty();
    var sessionModule = root.resolve("Ext").resolve("SessionModule.bsl");
    assertThat(Files.isRegularFile(sessionModule)).isTrue();

    // when: файл модуля контейнера удалён
    Files.delete(sessionModule);
    var report = configuration.update();

    // then: контейнер перечитан, список модулей свежий, изменение контейнера зарепорчено
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).contains(
      new UpdateReport.Change(CONFIGURATION_REF, UpdateReport.Kind.RELOADED));
    assertThat(configuration.getModules())
      .noneMatch(module -> module.getUri().toString().endsWith("SessionModule.bsl"));

    // и: маркер исчезнувшего файла модуля удалён
    assertThat(configuration.getSourceState().getMarkers()).doesNotContainKey(sessionModule);
  }

  @Test
  void forceUpdateRefreshesContainerModules(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var sessionModule = root.resolve("Ext").resolve("SessionModule.bsl");
    Files.delete(sessionModule);

    // when: принудительное обновление — конфигурация перечитывается целиком,
    // подмена заголовка переносит свежий список модулей
    var report = configuration.forceUpdate();

    // then: список модулей свежий
    assertThat(report.hasErrors()).isFalse();
    assertThat(configuration.getModules())
      .noneMatch(module -> module.getUri().toString().endsWith("SessionModule.bsl"));
  }

  // ==================== расхождение формата исходников ====================

  @Test
  void updateRejectsForeignFormatContamination(@TempDir Path tempDir) throws IOException {
    // given: EDT-конфигурация — формат зафиксирован при чтении
    var root = tempDir.resolve("configuration");
    PathUtils.copyDirectory(EDT_CONFIGURATION_FIXTURE, root);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());

    // when: в корень добавлен файл формата Designer — live-детект отдаёт
    // предпочтение Designer, расхождение с зафиксированным форматом
    Files.writeString(root.resolve("Configuration.xml"), "<MetaDataObject/>");
    var report = configuration.update();

    // then: критическая ошибка — расхождение форматов; модель нетронута
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("не совпадает"));
    assertThat(report.getChanges()).isEmpty();
    assertThat(configuration.getChildren()).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      assertThat(configuration.getChildren().get(i)).isSameAs(childrenBefore.get(i));
    }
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