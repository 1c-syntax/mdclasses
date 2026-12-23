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
import com.github._1c_syntax.bsl.mdo.Constant;
import com.github._1c_syntax.bsl.mdo.MD;
import com.github._1c_syntax.bsl.mdo.support.UsePurposes;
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
 * Публичные методы {@code ConfigurationExtension.update()} /
 * {@code ConfigurationExtension.update(Collection<Path>)} — единый конвейер
 * с {@link UpdateEngine}.
 * <p>
 * Кейсы: (1) мутация файла объекта расширения → RELOADED в отчёте, типизированный геттер
 * отдаёт НОВЫЙ экземпляр, идентичность неизменённых дочерних объектов сохранена;
 * (2) мутация файла конфигурации расширения → заголовок свежий, идентичность
 * контейнера сохранена, RELOADED контейнера в отчёте; (3) повторный update()
 * без изменений — пустой отчёт.
 * Фикстура — EDT-проект расширения {@code solutions/sol1/Расширение1}
 * (раскладка: {@code <корень>/src/Configuration/Configuration.mdo},
 * объект — {@code <корень>/src/<группа>/<Имя>/<Имя>.mdo}).
 * Мутации ФС — только на копии фикстура в {@code @TempDir}.
 * <p>
 * Файл конфигурации EDT содержит встроенный объект {@code <languages>}
 * (Language.Русский): ридер EDT кладёт его в дочерние объекты контейнера при
 * чтении, а читатель состава вычленяет имя из узла {@code <languages>} отдельной
 * веткой ({@code EDTChildrenConverter}) — язык входит в состав наравне с остальными
 * объектами: при обновлении переиспользуется, идентичность сохраняется,
 * DELETED не помечается (см. константу {@link #LANGUAGE_REF} и комментарии в кейсах).
 */
class ConfigurationExtensionUpdateTest {

  private static final Path EXT_FIXTURE =
    Path.of("src", "test", "resources", "solutions", "sol1", "Расширение1");

  private static final String CATALOG_NAME = "Расш1_Справочник3";
  private static final String CONSTANT_NAME = "Расш1_Константа1";

  /**
   * Встроенный объект {@code <languages>} файла конфигурации расширения: в дочерних
   * объектах контейнера есть (механизм ридера EDT); читатель состава вычленяет имя
   * из узла {@code <languages>} — язык входит в состав и при обновлении
   * переиспользуется (идентичность сохраняется).
   */
  private static final MdoReference LANGUAGE_REF = MdoReference.create(MDOType.LANGUAGE, "Русский");

  @Test
  void updateFromTrustedListReloadsMutatedObject(@TempDir Path tempDir) throws IOException {
    // given: расширение из копии фикстура; мутация XML-копии объекта (синоним)
    var root = copyExtensionFixture(tempDir);
    var ext = readExtension(root);
    var oldCatalog = findCatalog(ext);
    assertThat(oldCatalog.getSynonym().get("ru")).isEqualTo("Справочник3");
    var oldConstant = findConstant(ext);
    var oldLanguage = ext.findChild(LANGUAGE_REF).orElseThrow();

    var objectFile = objectFilePath(root, "Catalogs", CATALOG_NAME);
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<value>Справочник3</value>", "<value>Справочник3 изменён</value>"));

    // when: доверенный список изменённых файлов
    var report = ext.update(List.of(objectFile));

    // then: RELOADED изменённого объекта, типизированный геттер отдаёт НОВЫЙ экземпляр;
    // встроенный <languages> входит в состав (имя вычленяется отдельной веткой
    // EDTChildrenConverter) → переиспользован, в отчёте не фигурирует
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, CATALOG_NAME), UpdateReport.Kind.RELOADED));

    // и: встроенный <languages> переиспользован — идентичность сохранена
    var languageAfter = ext.findChild(LANGUAGE_REF);
    assertThat(languageAfter).isPresent();
    assertThat(languageAfter.get()).isSameAs(oldLanguage);

    var freshCatalog = findCatalog(ext);
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.getSynonym().get("ru")).isEqualTo("Справочник3 изменён");

    // и: findChild по старой ссылке возвращает новый экземпляр (кэши инвалидированы)
    var found = ext.findChild(oldCatalog.getMdoReference());
    assertThat(found).isPresent();
    assertThat(found.get()).isSameAs(freshCatalog);

    // и: данные старого экземпляра не перезаписаны
    assertThat(oldCatalog.getSynonym().get("ru")).isEqualTo("Справочник3");

    // и: неизменный объект — тот же экземпляр (идентичность сохранена)
    assertThat(findConstant(ext)).isSameAs(oldConstant);
  }

  @Test
  void updateNoArgsDetectsMutatedObjectByMarkers(@TempDir Path tempDir) throws IOException {
    // given: мутация XML-копии объекта — без явного списка, детект по маркерам
    var root = copyExtensionFixture(tempDir);
    var ext = readExtension(root);
    var oldCatalog = findCatalog(ext);

    var objectFile = objectFilePath(root, "Catalogs", CATALOG_NAME);
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<value>Справочник3</value>", "<value>Справочник3 изменён</value>"));

    // when: update() БЕЗ аргументов — сверка маркеров всех файлов
    var report = ext.update();

    // then: RELOADED по маркеру изменённого файла, типизированный геттер отдаёт НОВЫЙ экземпляр
    // (встроенный <languages> переиспользован: см. комментарий в кейсе
    // updateFromTrustedListReloadsMutatedObject)
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, CATALOG_NAME), UpdateReport.Kind.RELOADED));
    var freshCatalog = findCatalog(ext);
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.getSynonym().get("ru")).isEqualTo("Справочник3 изменён");

    // и: маркеры обработанных файлов (объект + файл конфигурации) обновлены
    assertThat(ext.getSourceState().isCurrent(objectFile)).isTrue();
    assertThat(ext.getSourceState().isCurrent(configurationFilePath(root))).isTrue();
  }

  @Test
  void updateOnCompositionChangeRefreshesHeaderKeepingIdentity(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyExtensionFixture(tempDir);
    var ext = readExtension(root);
    var childrenBefore = List.copyOf(ext.getChildren());
    assertThat(ext.getName()).isEqualTo("Расширение1");

    // when: мутация скаляра файла конфигурации (name) — update() БЕЗ аргументов
    // детектит изменение сам (маркер не совпал)
    var compositionFile = configurationFilePath(root);
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<name>Расширение1</name>", "<name>Расширение1Новое</name>"));
    var report = ext.update();

    // then: идентичность контейнера сохранена, заголовок свежий
    assertThat(report.hasErrors()).isFalse();
    assertThat(ext.getName()).isEqualTo("Расширение1Новое");
    assertThat(ext.getMdoReference())
      .isEqualTo(MdoReference.create(MDOType.CONFIGURATION, "Расширение1Новое"));

    // и: в отчёте RELOADED контейнера (файл конфигурации изменён — заголовок
    // переподменён); встроенный <languages> переиспользован и в отчёте не фигурирует
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(
        MdoReference.create(MDOType.CONFIGURATION, "Расширение1Новое"), UpdateReport.Kind.RELOADED));

    // и: идентичность всех дочерних объектов сохранена (включая встроенный
    // <languages>: он в составе — переиспользуется)
    var childrenAfter = ext.getChildren();
    for (var before : childrenBefore) {
      var after = childrenAfter.stream()
        .filter(child -> child.getMdoReference().equals(before.getMdoReference()))
        .findFirst();
      assertThat(after).isPresent();
      assertThat(after.get()).isSameAs(before);
    }
    // и: маркер файла конфигурации обновлён
    assertThat(ext.getSourceState().isCurrent(compositionFile)).isTrue();
  }

  @Test
  void updateRefreshesUsePurposesHeader(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyExtensionFixture(tempDir);
    var ext = readExtension(root);
    assertThat(ext.getUsePurposes()).containsExactly(UsePurposes.PLATFORM_APPLICATION);

    // when: мутация usePurposes файла конфигурации (PersonalComputer → MobileDevice),
    // update() БЕЗ аргументов детектит изменение сам (маркер не совпал)
    var compositionFile = configurationFilePath(root);
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<usePurposes>PersonalComputer</usePurposes>", "<usePurposes>MobileDevice</usePurposes>"));
    var report = ext.update();

    // then: заголовок свежий — usePurposes перечитаны из файла
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(
        MdoReference.create(MDOType.CONFIGURATION, "Расширение1"), UpdateReport.Kind.RELOADED));
    assertThat(ext.getUsePurposes()).containsExactly(UsePurposes.MOBILE_PLATFORM_APPLICATION);
  }

  @Test
  void updateWithMissingConfigurationFileKeepsModelUntouched(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyExtensionFixture(tempDir);
    var ext = readExtension(root);
    var childrenBefore = List.copyOf(ext.getChildren());

    // when: файл конфигурации EDT удалён с диска
    var compositionFile = configurationFilePath(root);
    Files.delete(compositionFile);
    var report = ext.update();

    // then: критическая ошибка — файла нет; формат НЕ детектируется заново
    // по наличию файлов (источник зафиксирован в SourceState); ранний выход
    // до мутаций: модель нетронута, изменений в отчёте нет
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(compositionFile);
      assertThat(error.message()).contains("Файл конфигурации отсутствует");
    });
    assertThat(report.getChanges()).isEmpty();
    assertThat(ext.getName()).isEqualTo("Расширение1");

    // и: идентичность всех дочерних объектов сохранена
    var childrenAfter = ext.getChildren();
    for (var before : childrenBefore) {
      var after = childrenAfter.stream()
        .filter(child -> child.getMdoReference().equals(before.getMdoReference()))
        .findFirst();
      assertThat(after).isPresent();
      assertThat(after.get()).isSameAs(before);
    }
  }

  @Test
  void updateNoArgsWithoutChangesReturnsEmptyReport(@TempDir Path tempDir) throws IOException {
    // given: с момента чтения ничего не менялось — все маркеры свежи
    var root = copyExtensionFixture(tempDir);
    var ext = readExtension(root);
    var childrenBefore = List.copyOf(ext.getChildren());

    // when: повторный update() без изменений
    var report = ext.update();

    // then: ранний выход по отсутствию работы — пустой отчёт (isEmpty проверяет
    // и изменения, и ошибки), мутаций нет: дети — те же экземпляры
    assertThat(report.isEmpty()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors()).isEmpty();
    assertIdentityOfChildrenKept(ext, childrenBefore);
  }

  private static Path copyExtensionFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("ext");
    PathUtils.copyDirectory(EXT_FIXTURE, root);
    return root;
  }

  private static ConfigurationExtension readExtension(Path root) {
    return (ConfigurationExtension) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
  }

  /** Путь к файлу конфигурации расширения: {@code <корень>/src/Configuration/Configuration.mdo} */
  private static Path configurationFilePath(Path root) {
    return root.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
  }

  /** Путь к файлу описания объекта: {@code <корень>/src/<группа>/<Имя>/<Имя>.mdo} */
  private static Path objectFilePath(Path root, String group, String name) {
    return root.resolve("src").resolve(group).resolve(name).resolve(name + ".mdo");
  }

  private static Catalog findCatalog(ConfigurationExtension ext) {
    return ext.getCatalogs().stream()
      .filter(catalog -> CATALOG_NAME.equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }

  private static Constant findConstant(ConfigurationExtension ext) {
    return ext.getConstants().stream()
      .filter(anConstant -> CONSTANT_NAME.equals(anConstant.getName()))
      .findFirst()
      .orElseThrow();
  }

  /** Идентичность дочерних объектов: каждый прежний ребёнок присутствует в составе и тот же экземпляр */
  private static void assertIdentityOfChildrenKept(ConfigurationExtension ext, List<MD> childrenBefore) {
    var childrenAfter = ext.getChildren();
    for (var before : childrenBefore) {
      var after = childrenAfter.stream()
        .filter(child -> child.getMdoReference().equals(before.getMdoReference()))
        .findFirst()
        .orElseThrow(() -> new AssertionError("Дочерний объект пропал из состава: " + before.getMdoReference()));
      assertThat(after).isSameAs(before);
    }
  }
}