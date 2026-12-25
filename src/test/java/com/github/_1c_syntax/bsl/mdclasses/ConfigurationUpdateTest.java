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
import com.github._1c_syntax.bsl.mdo.Enum;
import com.github._1c_syntax.bsl.mdo.MD;
import com.github._1c_syntax.bsl.mdo.support.UsePurposes;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import com.github._1c_syntax.bsl.types.ScriptVariant;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Фаза применения {@link UpdateEngine} + публичные методы
 * {@code Configuration.update(Collection<Path>)} / {@code Configuration.forceUpdate()}.
 * <p>
 * Кейсы: (1) мутация объекта → типизированный геттер и findChild отдают НОВЫЙ экземпляр;
 * (2) неизменённые объекты — те же экземпляры (идентичность сохраняется);
 * (3) порядок типизированных списков = порядок свежего чтения состава;
 * (4) индексы (childrenByMdoRef, modulesByURI) свежие после инвалидации managed-кэшей;
 * (5) маркеры SourceState обновлены после применения;
 * (6) битый XML — ошибка в отчёте, модель нетронута (старый экземпляр сохранён,
 * RELOADED/DELETED для битого объекта нет);
 * (7) изменение файла конфигурации — заголовок свежий, идентичность контейнера
 * сохранена, RELOADED контейнера в отчёте;
 * (8) новый файл модуля без маркера: обнаруживается обходом дерева при update(),
 * файл получает маркер и маппинг «файл → владелец»; явный список с новым путём —
 * полное перечитывание, владелец резолвится по свежему маппингу;
 * (9) файл модуля контейнера: список модулей обновляется перечитыванием
 * конфигурации; принудительное обновление переносит свежий список модулей.
 * Мутации ФС — только на копиях designer-фикстура в {@code @TempDir}.
 */
class ConfigurationUpdateTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");

  private static final String CATALOG_FULL_NAME = "Catalog.Справочник1";

  @Test
  void updateReplacesMutatedObjectWithFreshInstance(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии фикстура; мутация XML-копии объекта
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    assertThat(oldCatalog.isHierarchical()).isFalse();

    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));

    // when
    var report = configuration.update(List.of(objectFile));

    // then: типизированный геттер отдаёт НОВЫЙ экземпляр со свежими данными
    assertThat(report.hasErrors()).isFalse();
    var freshCatalog = findCatalog(configuration);
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.isHierarchical()).isTrue();

    // и: findChild по ссылке возвращает новый экземпляр (контракт ChildrenOwner)
    var found = configuration.findChild(oldCatalog.getMdoReference());
    assertThat(found).isPresent().containsSame(freshCatalog);

    // и: данные старого экземпляра не перезаписаны
    assertThat(oldCatalog.isHierarchical()).isFalse();
  }

  @Test
  void updateKeepsIdentityOfUnchangedObjects(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var oldEnum = findEnum(configuration);
    var childrenBefore = List.copyOf(configuration.getChildren());

    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));

    // when
    var report = configuration.update(List.of(objectFile));

    // then: в отчёте только RELOADED изменённого объекта
    assertThat(report.getErrors()).isEmpty();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));

    // и: изменённый объект — новый экземпляр, неизменный — тот же экземпляр
    assertThat(findCatalog(configuration)).isNotSameAs(oldCatalog);
    assertThat(findEnum(configuration)).isSameAs(oldEnum);

    // и: все остальные дети — те же экземпляры на своих позициях нового порядка
    var childrenAfter = configuration.getChildren();
    assertThat(childrenAfter).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      var before = childrenBefore.get(i);
      var after = childrenAfter.get(i);
      if (before == oldCatalog) {
        assertThat(after).isNotSameAs(before);
      } else {
        assertThat(after).isSameAs(before);
      }
    }
  }

  @Test
  void updateOrdersTypedListsByFreshCompositionOrder(@TempDir Path tempDir) throws IOException {
    // given: порядок состава изменён (Русский и Албанский переставлены),
    // плюс мутация файла объекта — триггер обновления
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    assertThat(configuration.getLanguages()).extracting(MD::getName)
      .containsExactly("Русский", "Албанский", "Японский");

    var compositionFile = root.resolve("Configuration.xml");
    var compositionText = Files.readString(compositionFile)
      .replace("<Language>Русский</Language>", "<Language>__TMP__</Language>")
      .replace("<Language>Албанский</Language>", "<Language>Русский</Language>")
      .replace("<Language>__TMP__</Language>", "<Language>Албанский</Language>");
    Files.writeString(compositionFile, compositionText);

    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));

    // when: в списке изменённых только файл объекта — файл конфигурации на диске тоже изменён,
    // но detect доверяет списку вызывающей стороны
    configuration.update(List.of(objectFile));

    // then: порядок типизированного списка = порядок свежего чтения состава
    assertThat(configuration.getLanguages()).extracting(MD::getName)
      .containsExactly("Албанский", "Русский", "Японский");

    // и: порядок плоского списка детей — тоже из источника
    var freshOrder = CompositionReader.of(root).compositionFullNames();
    assertThat(configuration.getChildren())
      .extracting(child -> child.getMdoReference().getMdoRef(ScriptVariant.ENGLISH))
      .containsExactlyElementsOf(freshOrder);
  }

  @Test
  void updateRefreshesIndexesAfterCacheInvalidation(@TempDir Path tempDir) throws IOException {
    // given: managed-кэши прогреты на СТАРЫХ экземплярах
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var childrenByRefBefore = configuration.getChildrenByMdoRef();
    assertThat(childrenByRefBefore.get(MdoReference.create(MDOType.CATALOG, "Справочник1")))
      .isSameAs(oldCatalog);
    var modulesByUriBefore = configuration.getModulesByURI();
    var oldCatalogModules = List.copyOf(oldCatalog.getModules());
    assertThat(oldCatalogModules).isNotEmpty();

    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));

    // when
    configuration.update(List.of(objectFile));

    // then: индекс детей согласован с новым составом — старого экземпляра нет
    var freshCatalog = findCatalog(configuration);
    var childrenByRefAfter = configuration.getChildrenByMdoRef();
    assertThat(childrenByRefAfter).isNotSameAs(childrenByRefBefore);
    assertThat(childrenByRefAfter.get(MdoReference.create(MDOType.CATALOG, "Справочник1")))
      .isSameAs(freshCatalog);
    // сверка по идентичности: equals у MDO value-based (uuid+name),
    // свежий и старый экземпляры одного объекта равны, но НЕ один и тот же экземпляр
    assertThat(childrenByRefAfter.values()).noneMatch(child -> child == oldCatalog);

    // и: индекс модулей — свежие экземпляры модулей изменённого объекта
    var modulesByUriAfter = configuration.getModulesByURI();
    for (var module : oldCatalogModules) {
      assertThat(modulesByUriAfter.get(module.getUri()))
        .isNotNull()
        .isNotSameAs(modulesByUriBefore.get(module.getUri()));
    }
  }

  @Test
  void updateRefreshesSourceStateMarkers(@TempDir Path tempDir) throws IOException {
    // given: файл изменён после чтения — маркер при чтении устарел
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));
    assertThat(configuration.getSourceState().isCurrent(objectFile)).isFalse();

    // when
    configuration.update(List.of(objectFile));

    // then: маркеры обработанных файлов (объект + файл конфигурации) обновлены
    assertThat(configuration.getSourceState().isCurrent(objectFile)).isTrue();
    assertThat(configuration.getSourceState().isCurrent(root.resolve("Configuration.xml"))).isTrue();
  }

  @Test
  void updateWithBrokenXmlKeepsModelUntouched(@TempDir Path tempDir) throws IOException {
    // given: копия файла объекта испорчена в невалидный XML (незакрытые теги)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var childrenBefore = List.copyOf(configuration.getChildren());

    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, "<MetaDataObject>\n\t<Catalog>\n\t\t<Name>Справочник1</Name>");

    // when
    var report = configuration.update(List.of(objectFile));

    // then: ошибка — в отчёте; модель нетронута: битый объект со СТАРЫМ экземпляром,
    // RELOADED/DELETED для него нет (ошибка перечитывания не прерывает apply)
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.mdoReference()).isEqualTo(MdoReference.create(MDOType.CATALOG, "Справочник1"));
      assertThat(error.message()).contains("Не удалось перечитать объект", CATALOG_FULL_NAME);
    });
    assertThat(report.getChanges()).isEmpty();
    assertModelUntouched(configuration, childrenBefore);
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
  }

  @Test
  void updateOnCompositionChangeRefreshesHeaderKeepingIdentity(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());
    assertThat(configuration.getName()).isEqualTo("Конфигурация");

    // when: мутируем скаляр файла конфигурации (Name) — единственное изменение
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Name>Конфигурация</Name>", "<Name>НоваяКонфигурация</Name>"));
    var report = configuration.update(List.of(compositionFile));

    // then: идентичность контейнера сохранена, заголовок свежий
    assertThat(report.hasErrors()).isFalse();
    assertThat(configuration.getName()).isEqualTo("НоваяКонфигурация");
    assertThat(configuration.getMdoReference())
      .isEqualTo(MdoReference.create(MDOType.CONFIGURATION, "НоваяКонфигурация"));

    // и: в отчёте RELOADED контейнера
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(
        MdoReference.create(MDOType.CONFIGURATION, "НоваяКонфигурация"), UpdateReport.Kind.RELOADED));

    // и: дети — те же экземпляры (состав не менялся)
    assertModelUntouched(configuration, childrenBefore);
  }

  @Test
  void updateRefreshesUsePurposesHeader(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    assertThat(configuration.getUsePurposes())
      .containsExactly(UsePurposes.PLATFORM_APPLICATION, UsePurposes.MOBILE_PLATFORM_APPLICATION);

    // when: мутация UsePurposes файла конфигурации (удаление MobileDevice)
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<v8:Value xsi:type=\"app:ApplicationUsePurpose\">MobileDevice</v8:Value>", ""));
    var report = configuration.update(List.of(compositionFile));

    // then: заголовок свежий — usePurposes перечитаны из файла
    // (copyHeaderFrom переподменяет все заголовочные поля контейнера)
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(
        MdoReference.create(MDOType.CONFIGURATION, "Конфигурация"), UpdateReport.Kind.RELOADED));
    assertThat(configuration.getUsePurposes()).containsExactly(UsePurposes.PLATFORM_APPLICATION);
  }

  @Test
  void updateWithMissingConfigurationFileKeepsModelUntouched(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());

    // when: файл конфигурации удалён с диска
    var compositionFile = root.resolve("Configuration.xml");
    Files.delete(compositionFile);
    var report = configuration.update();

    // then: критическая ошибка — файла нет; ранний выход до мутаций: модель
    // нетронута (заголовок цел, дети — те же экземпляры), изменений в отчёте нет
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(compositionFile);
      assertThat(error.message()).contains("Файл конфигурации отсутствует");
    });
    assertThat(report.getChanges()).isEmpty();
    assertThat(configuration.getName()).isEqualTo("Конфигурация");
    assertModelUntouched(configuration, childrenBefore);
  }

  @Test
  void updateProducesImmutableCollections(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));

    // when
    configuration.update(List.of(objectFile));

    // then: типизированные списки и children после подмены неизменяемы — согласованность
    // с builder-путём (@Singular — unmodifiableList) и children (List.copyOf).
    var catalogs = configuration.getCatalogs();
    assertThatThrownBy(() -> catalogs.add(null))
      .isInstanceOf(UnsupportedOperationException.class);
    var enums = configuration.getEnums();
    assertThatThrownBy(() -> enums.add(null))
      .isInstanceOf(UnsupportedOperationException.class);
    var children = configuration.getChildren();
    assertThatThrownBy(() -> children.add(null))
      .isInstanceOf(UnsupportedOperationException.class);
  }

  // ==================== update() — сверка маркеров всех файлов ====================

  @Test
  void updateNoArgsDetectsMutatedObjectByMarkers(@TempDir Path tempDir) throws IOException {
    // given: мутация XML-копии объекта — без явного списка, детект по маркерам
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    assertThat(oldCatalog.isHierarchical()).isFalse();

    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));

    // when: update() БЕЗ аргументов — сверка маркеров всех файлов
    var report = configuration.update();

    // then: RELOADED по маркеру изменённого файла, типизированный геттер отдаёт НОВЫЙ экземпляр
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));
    var freshCatalog = findCatalog(configuration);
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.isHierarchical()).isTrue();

    // и: findChild по старой ссылке возвращает новый экземпляр; данные старого не перезаписаны
    var found = configuration.findChild(oldCatalog.getMdoReference());
    assertThat(found).isPresent().containsSame(freshCatalog);
    assertThat(oldCatalog.isHierarchical()).isFalse();
  }

  @Test
  void updateNoArgsDetectsAddedObjectViaChangedComposition(@TempDir Path tempDir) throws IOException {
    // given: файл объекта добавлен в копию И файл конфигурации обновлён
    // (образец — кейс (c) UpdateEngineDeltaTest): Enums/Перечисление2.xml
    // + <Enum>Перечисление2</Enum>. Сам новый файл в маркерах отсутствует —
    // детекция идёт через изменённый файл конфигурации (маркер не совпал)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldEnum = findEnum(configuration);

    var sourceEnum = Files.readString(root.resolve("Enums").resolve("Перечисление1.xml"));
    Files.writeString(root.resolve("Enums").resolve("Перечисление2.xml"),
      sourceEnum.replace("<Name>Перечисление1</Name>", "<Name>Перечисление2</Name>"));
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Enum>Перечисление1</Enum>", "<Enum>Перечисление1</Enum>\n\t\t\t<Enum>Перечисление2</Enum>"));

    // when
    var report = configuration.update();

    // then: CREATED нового объекта (найден через свежий порядок состава)
    // + RELOADED контейнера (файл конфигурации изменён — заголовок переподменён)
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.ENUM, "Перечисление2"), UpdateReport.Kind.CREATED),
      new UpdateReport.Change(MdoReference.create(MDOType.CONFIGURATION, "Конфигурация"), UpdateReport.Kind.RELOADED));

    // и: новый объект в типизированном списке, старый экземпляр не затронут
    var freshEnum = configuration.getEnums().stream()
      .filter(anEnum -> "Перечисление2".equals(anEnum.getName()))
      .findFirst()
      .orElseThrow();
    assertThat(freshEnum.getName()).isEqualTo("Перечисление2");
    assertThat(findEnum(configuration)).isSameAs(oldEnum);
  }

  @Test
  void updateAfterCreateAddsNewFileMarkersAndOwnerMapping(@TempDir Path tempDir) throws IOException {
    // given: файл объекта добавлен в копию И файл конфигурации обновлён
    // (образец — updateNoArgsDetectsAddedObjectViaChangedComposition)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);

    var sourceEnum = Files.readString(root.resolve("Enums").resolve("Перечисление1.xml"));
    Files.writeString(root.resolve("Enums").resolve("Перечисление2.xml"),
      sourceEnum.replace("<Name>Перечисление1</Name>", "<Name>Перечисление2</Name>"));
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Enum>Перечисление1</Enum>", "<Enum>Перечисление1</Enum>\n\t\t\t<Enum>Перечисление2</Enum>"));

    // when
    var report = configuration.update();
    assertThat(report.hasErrors()).isFalse();

    // then: файл нового объекта получил маркер и маппинг «файл → владелец»:
    // состав изменился, поэтому маппинг перехватывается заново — иначе следующий
    // update() пройдёт перебором маркеров и пропустит изменения нового файла
    var newObjectFile = root.resolve("Enums").resolve("Перечисление2.xml");
    assertThat(configuration.getSourceState().isCurrent(newObjectFile)).isTrue();
    assertThat(configuration.getSourceState().ownerOf(newObjectFile))
      .contains(MdoReference.create(MDOType.ENUM, "Перечисление2"));
  }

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
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));
    var freshCatalog = findCatalog(configuration);
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.getModules())
      .anyMatch(module -> module.getUri().toString().endsWith("ObjectModule.bsl"));

    // и: новый файл получил маркер и маппинг «файл → владелец»
    assertThat(configuration.getSourceState().isCurrent(newModule)).isTrue();
    assertThat(configuration.getSourceState().ownerOf(newModule))
      .contains(MdoReference.create(MDOType.CATALOG, "Справочник1"));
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
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));
    assertThat(findCatalog(configuration)).isNotSameAs(oldCatalog);
  }

  @Test
  void updateNoArgsDetectsDeletedObjectAndRemovesMarker(@TempDir Path tempDir) throws IOException {
    // given: файл объекта удалён из копии И запись убрана из состава
    // (образец — кейс (d) UpdateEngineDeltaTest)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);

    var deletedFile = root.resolve("Enums").resolve("Перечисление1.xml");
    Files.delete(deletedFile);
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Enum>Перечисление1</Enum>", ""));

    // when: детект по маркерам — исчезнувший файл isCurrent == false,
    // состав изменён → удаление подтверждается свежим составом
    var report = configuration.update();

    // then: DELETED старого экземпляра + RELOADED контейнера (файл конфигурации изменён);
    // ошибок нет: владельца уже нет в свежем составе файла конфигурации —
    // его файл не перечитывался, удаление подтверждается составом
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.ENUM, "Перечисление1"), UpdateReport.Kind.DELETED),
      new UpdateReport.Change(MdoReference.create(MDOType.CONFIGURATION, "Конфигурация"), UpdateReport.Kind.RELOADED));
    assertThat(report.getErrors()).isEmpty();

    // и: удалённого объекта в модели больше нет
    assertThat(configuration.getEnums()).noneMatch(anEnum -> "Перечисление1".equals(anEnum.getName()));

    // и: маркер исчезнувшего файла удалён из SourceState
    assertThat(configuration.getSourceState().getMarkers()).doesNotContainKey(deletedFile);
  }

  @Test
  void updateNoArgsDetectsCompositionChangeAndRefreshesHeader(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());
    assertThat(configuration.getName()).isEqualTo("Конфигурация");

    // when: мутация скаляра файла конфигурации (Name) — маркер не совпал,
    // update() БЕЗ аргументов детектит изменение сам
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Name>Конфигурация</Name>", "<Name>НоваяКонфигурация</Name>"));
    var report = configuration.update();

    // then: идентичность контейнера сохранена, заголовок свежий,
    // RELOADED контейнера в отчёте
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(
        MdoReference.create(MDOType.CONFIGURATION, "НоваяКонфигурация"), UpdateReport.Kind.RELOADED));
    assertThat(configuration.getName()).isEqualTo("НоваяКонфигурация");
    assertThat(configuration.getMdoReference())
      .isEqualTo(MdoReference.create(MDOType.CONFIGURATION, "НоваяКонфигурация"));

    // и: дети — те же экземпляры (состав не менялся)
    assertModelUntouched(configuration, childrenBefore);
    // и: маркер файла конфигурации обновлён
    assertThat(configuration.getSourceState().isCurrent(compositionFile)).isTrue();
  }

  @Test
  void updateNoArgsReportsBrokenXmlAndKeepsModelUntouched(@TempDir Path tempDir) throws IOException {
    // given: копия файла объекта испорчена в невалидный XML (незакрытые теги)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var childrenBefore = List.copyOf(configuration.getChildren());

    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, "<MetaDataObject>\n\t<Catalog>\n\t\t<Name>Справочник1</Name>");

    // when
    var report = configuration.update();

    // then: ошибка — в отчёте; модель нетронута: битый объект со СТАРЫМ экземпляром
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.mdoReference()).isEqualTo(MdoReference.create(MDOType.CATALOG, "Справочник1"));
      assertThat(error.message()).contains("Не удалось перечитать объект", CATALOG_FULL_NAME);
    });
    assertThat(report.getChanges()).isEmpty();
    assertModelUntouched(configuration, childrenBefore);
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
  }

  @Test
  void updateNoArgsTreatsTouchAsSafeReload(@TempDir Path tempDir) throws IOException {
    // given: touch без изменения содержимого — mtime сдвинут, размер тот же
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);

    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    var shiftedMtime = Files.getLastModifiedTime(objectFile).toMillis() + 5_000;
    Files.setLastModifiedTime(objectFile, FileTime.fromMillis(shiftedMtime));

    // when: маркер не совпал (mtime) — ложное срабатывание
    var report = configuration.update();

    // then: безопасный RELOADED: объект лишним разом перечитан,
    // но данные идентичны — содержимое файла не менялось
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));
    var freshCatalog = findCatalog(configuration);
    assertThat(freshCatalog).isNotSameAs(oldCatalog); // ложное срабатывание сработало — перегруз состоялся
    assertThat(freshCatalog.getName()).isEqualTo(oldCatalog.getName());
    assertThat(freshCatalog.isHierarchical()).isEqualTo(oldCatalog.isHierarchical());
    assertThat(freshCatalog.isHierarchical()).isFalse();
  }

  @Test
  void updateNoArgsWithoutChangesReturnsEmptyReport(@TempDir Path tempDir) throws IOException {
    // given: с момента чтения ничего не менялось — все маркеры свежи
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());

    // when: повторный update() без изменений
    var report = configuration.update();

    // then: hasWork-ранний выход — пустой отчёт (isEmpty проверяет и changes, и errors),
    // мутаций нет: дети — те же экземпляры
    assertThat(report.isEmpty()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors()).isEmpty();
    assertModelUntouched(configuration, childrenBefore);
  }

  @Test
  void updateNoArgsOnEmptyConfigurationReturnsErrorReport() {
    // given: EMPTY не читался с диска — sourceState == null
    // when
    var report = Configuration.EMPTY.update();

    // then: защитная проверка run() — Error-отчёт «Контейнер не читался с диска...», без исключения;
    // модель не тронута
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("Контейнер не читался с диска"));
    assertThat(report.getChanges()).isEmpty();
    assertThat(Configuration.EMPTY.getChildren()).isEmpty();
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
      new UpdateReport.Change(
        MdoReference.create(MDOType.CONFIGURATION, "Конфигурация"), UpdateReport.Kind.RELOADED));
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

  private static Enum findEnum(Configuration configuration) {
    return configuration.getEnums().stream()
      .filter(anEnum -> "Перечисление1".equals(anEnum.getName()))
      .findFirst()
      .orElseThrow();
  }

  private static void assertModelUntouched(Configuration configuration, List<MD> childrenBefore) {
    assertThat(configuration.getChildren()).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      assertThat(configuration.getChildren().get(i)).isSameAs(childrenBefore.get(i));
    }
  }
}
