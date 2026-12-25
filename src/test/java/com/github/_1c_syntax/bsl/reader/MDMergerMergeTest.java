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
package com.github._1c_syntax.bsl.reader;

import com.github._1c_syntax.bsl.mdclasses.Configuration;
import com.github._1c_syntax.bsl.mdclasses.ConfigurationExtension;
import com.github._1c_syntax.bsl.mdclasses.MDCReadSettings;
import com.github._1c_syntax.bsl.mdclasses.MDClasses;
import com.github._1c_syntax.bsl.mdo.Catalog;
import com.github._1c_syntax.bsl.mdo.CommonForm;
import com.github._1c_syntax.bsl.mdo.MD;
import com.github._1c_syntax.bsl.mdo.Module;
import com.github._1c_syntax.bsl.mdo.storage.EmptyFormData;
import com.github._1c_syntax.bsl.mdo.storage.FormData;
import com.github._1c_syntax.bsl.mdo.storage.ManagedFormData;
import com.github._1c_syntax.bsl.mdo.storage.form.FormAddition;
import com.github._1c_syntax.bsl.mdo.storage.form.FormButton;
import com.github._1c_syntax.bsl.mdo.storage.form.FormContextMenu;
import com.github._1c_syntax.bsl.mdo.storage.form.FormDecoration;
import com.github._1c_syntax.bsl.mdo.storage.form.FormElement;
import com.github._1c_syntax.bsl.mdo.storage.form.FormEventHandler;
import com.github._1c_syntax.bsl.mdo.storage.form.FormExtendedTooltip;
import com.github._1c_syntax.bsl.mdo.storage.form.FormField;
import com.github._1c_syntax.bsl.mdo.storage.form.FormGroup;
import com.github._1c_syntax.bsl.mdo.storage.form.FormTable;
import com.github._1c_syntax.bsl.mdo.storage.form.FormUnknown;
import com.github._1c_syntax.bsl.mdo.support.UsePurposes;
import com.github._1c_syntax.bsl.test_utils.Fixtures;
import com.github._1c_syntax.bsl.test_utils.assertions.Assertions;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import com.github._1c_syntax.bsl.types.ModuleType;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.aggregator.ArgumentsAccessor;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MDMergerMergeTest {

  private static Path basePath(boolean isEDT, String pack) {
    return isEDT
      ? Path.of("src/test/resources/ext/edt/" + pack + "/configuration")
      : Path.of("src/test/resources/ext/designer/" + pack);
  }

  @ParameterizedTest
  @CsvSource(
    {
      "false, mdclasses, mdclasses_ext",
      "true, mdclasses, mdclasses_ext"
    }
  )
  void testMergePreservesChildTypes(ArgumentsAccessor argumentsAccessor) {
    var isEDT = argumentsAccessor.getBoolean(0);
    var basePack = argumentsAccessor.getString(1);
    var extPack = argumentsAccessor.getString(2);

    var settings = MDCReadSettings.DEFAULT;
    var baseCfgs = MDClasses.createConfigurations(basePath(isEDT, basePack), settings);
    var extCfgs = MDClasses.createConfigurations(basePath(isEDT, extPack), settings);

    var base = (Configuration) baseCfgs.stream()
      .filter(Configuration.class::isInstance)
      .findFirst().orElseThrow();
    var ext = (ConfigurationExtension) extCfgs.stream()
      .filter(ConfigurationExtension.class::isInstance)
      .findFirst().orElseThrow();

    var merged = MDMerger.merge(base, ext);

    // Расширение изменяет Справочник1 (уже есть в базе) и добавляет Справочник2
    // В результате должно быть 2 справочника: базовый + новый из расширения
    assertThat(merged.getCatalogs()).hasSize(2);

    // Проверяем, что дочерние объекты сохранились в объединённом Справочник1
    var catalog1 = merged.getCatalogs().stream()
      .filter(c -> "Справочник1".equals(c.getName()))
      .findFirst().orElseThrow();

    // Базовый Справочник1: 3 реквизита, 1 табличная часть, 3 формы, 1 шаблон, 1 команда
    // После слияния все типы дочерних объектов должны быть непусты
    assertThat(catalog1.getAttributes()).as("Реквизиты должны сохраниться").isNotEmpty();
    assertThat(catalog1.getTabularSections()).as("Табличные части должны сохраниться").isNotEmpty();
    assertThat(catalog1.getForms()).as("Формы должны сохраниться").isNotEmpty();
    assertThat(catalog1.getTemplates()).as("Шаблоны должны сохраниться").isNotEmpty();
    assertThat(catalog1.getCommands()).as("Команды должны сохраниться").isNotEmpty();
  }

  @ParameterizedTest
  @CsvSource(
    {
      "false, mdclasses_ext",
      "true, mdclasses_ext"
    }
  )
  void testMergeWithEmptyBase(ArgumentsAccessor argumentsAccessor) {
    var isEDT = argumentsAccessor.getBoolean(0);
    var extPack = argumentsAccessor.getString(1);

    var extCfgs = MDClasses.createConfigurations(basePath(isEDT, extPack), MDCReadSettings.DEFAULT);
    var ext = (ConfigurationExtension) extCfgs.stream()
      .filter(ConfigurationExtension.class::isInstance)
      .findFirst().orElseThrow();

    var merged = MDMerger.merge(Configuration.EMPTY, ext);

    // Расширение содержит 2 справочника: Справочник1 (adopted) и Справочник2 (новый)
    assertThat(merged.getCatalogs()).hasSize(2);
    assertThat(merged.getCatalogs().getFirst().getAttributes()).isNotEmpty();
    assertThat(merged.getUsePurposes()).containsExactly(UsePurposes.PLATFORM_APPLICATION);
  }

  @ParameterizedTest
  @CsvSource(
    {
      "false, mdclasses, mdclasses_ext",
      "true, mdclasses, mdclasses_ext"
    }
  )
  void testMergeAllReturnsProvenance(ArgumentsAccessor argumentsAccessor) {
    var isEDT = argumentsAccessor.getBoolean(0);
    var basePack = argumentsAccessor.getString(1);
    var extPack = argumentsAccessor.getString(2);

    var settings = MDCReadSettings.DEFAULT;
    var baseCfgs = MDClasses.createConfigurations(basePath(isEDT, basePack), settings);
    var extCfgs = MDClasses.createConfigurations(basePath(isEDT, extPack), settings);

    var base = (Configuration) baseCfgs.stream()
      .filter(Configuration.class::isInstance)
      .findFirst().orElseThrow();
    var ext = (ConfigurationExtension) extCfgs.stream()
      .filter(ConfigurationExtension.class::isInstance)
      .findFirst().orElseThrow();

    var result = MDMerger.mergeAll(base, List.of(ext));

    assertThat(result.configuration()).isNotNull();
    assertThat(result.provenance()).isNotEmpty();

    // Проверяем происхождение справочника, который есть и в базе, и в расширении
    var catalogRef = result.configuration().getCatalogs().stream()
      .filter(c -> "Справочник1".equals(c.getName()))
      .findFirst().orElseThrow()
      .getMdoReference();
    var prov = result.provenance().get(catalogRef);
    assertThat(prov).isNotNull();
    assertThat(prov.getOwnerRef())
      .as("Объект из базы должен иметь ownerRef = базовая конфигурация")
      .isEqualTo(base.getMdoReference());
    assertThat(prov.getObjectBelonging()).isNotNull();
    // Расширение модифицирует Справочник1 — проверяем, что ref расширения попал в modifiedByExtensionRefs
    assertThat(prov.getModifiedByExtensionRefs())
      .as("Расширение, модифицирующее объект, должно быть в modifiedByExtensionRefs")
      .contains(ext.getMdoReference());

    // Проверяем происхождение справочника, которого нет в базе (только в расширении)
    var catalog2Ref = result.configuration().getCatalogs().stream()
      .filter(c -> "Справочник2".equals(c.getName()))
      .findFirst().orElseThrow()
      .getMdoReference();
    var prov2 = result.provenance().get(catalog2Ref);
    assertThat(prov2).isNotNull();
    assertThat(prov2.getOwnerRef())
      .as("Новый объект из расширения должен иметь ownerRef = расширение")
      .isEqualTo(ext.getMdoReference());
    assertThat(prov2.getModifiedByExtensionRefs())
      .as("Новый объект не модифицировался расширениями")
      .isEmpty();
  }

  @ParameterizedTest
  @CsvSource(
    {
      "false, mdclasses, mdclasses_ext",
      "true, mdclasses, mdclasses_ext"
    }
  )
  void testMergeAllPreservesObjects(ArgumentsAccessor argumentsAccessor) {
    var isEDT = argumentsAccessor.getBoolean(0);
    var basePack = argumentsAccessor.getString(1);
    var extPack = argumentsAccessor.getString(2);

    var settings = MDCReadSettings.DEFAULT;
    var baseCfgs = MDClasses.createConfigurations(basePath(isEDT, basePack), settings);
    var extCfgs = MDClasses.createConfigurations(basePath(isEDT, extPack), settings);

    var base = (Configuration) baseCfgs.stream()
      .filter(Configuration.class::isInstance)
      .findFirst().orElseThrow();
    var ext = (ConfigurationExtension) extCfgs.stream()
      .filter(ConfigurationExtension.class::isInstance)
      .findFirst().orElseThrow();

    var result = MDMerger.mergeAll(base, List.of(ext));

    // В базе 1 справочник, расширение добавляет ещё 1 — всего 2
    assertThat(result.configuration().getCatalogs()).hasSize(2);
    // Проверяем, что дочерние объекты не потерялись при слиянии
    var catalog1 = result.configuration().getCatalogs().stream()
      .filter(c -> "Справочник1".equals(c.getName()))
      .findFirst().orElseThrow();
    assertThat(catalog1.getAttributes()).isNotEmpty();
    assertThat(catalog1.getForms()).isNotEmpty();
  }

  @Test
  void mergeFormatsProduceIdenticalResult() {
    var desPath = Path.of("src/test/resources/ext/designer/mdclasses");
    var desExtPath = Path.of("src/test/resources/ext/designer/mdclasses_ext");
    var edtPath = Path.of("src/test/resources/ext/edt/mdclasses/configuration");
    var edtExtPath = Path.of("src/test/resources/ext/edt/mdclasses_ext/configuration");

    var settings = MDCReadSettings.DEFAULT;

    var desBase = (Configuration) MDClasses.createConfigurations(desPath, settings).stream()
      .filter(Configuration.class::isInstance).findFirst().orElseThrow();
    var desExt = (ConfigurationExtension) MDClasses.createConfigurations(desExtPath, settings).stream()
      .filter(ConfigurationExtension.class::isInstance).findFirst().orElseThrow();
    var desMerged = MDMerger.merge(desBase, desExt);

    var edtBase = (Configuration) MDClasses.createConfigurations(edtPath, settings).stream()
      .filter(Configuration.class::isInstance).findFirst().orElseThrow();
    var edtExt = (ConfigurationExtension) MDClasses.createConfigurations(edtExtPath, settings).stream()
      .filter(ConfigurationExtension.class::isInstance).findFirst().orElseThrow();
    var edtMerged = MDMerger.merge(edtBase, edtExt);

    Assertions.assertThat(Fixtures.asJson(desMerged), true)
      .isEqual(Fixtures.asJson(edtMerged));
  }

  @ParameterizedTest
  @CsvSource(
    {
      "false, mdclasses, mdclasses_ext",
      "true, mdclasses, mdclasses_ext"
    }
  )
  void testMergePreservesAdoptedCommonModuleUri(ArgumentsAccessor argumentsAccessor) {
    var isEDT = argumentsAccessor.getBoolean(0);
    var basePack = argumentsAccessor.getString(1);
    var extPack = argumentsAccessor.getString(2);

    var settings = MDCReadSettings.DEFAULT;
    var base = (Configuration) MDClasses.createConfigurations(basePath(isEDT, basePack), settings).stream()
      .filter(Configuration.class::isInstance)
      .findFirst().orElseThrow();
    var ext = (ConfigurationExtension) MDClasses.createConfigurations(basePath(isEDT, extPack), settings).stream()
      .filter(ConfigurationExtension.class::isInstance)
      .findFirst().orElseThrow();

    var extUri = ext.findCommonModule("ПростойОбщийМодуль").orElseThrow().getUri();
    var baseUri = base.findCommonModule("ПростойОбщийМодуль").orElseThrow().getUri();

    var merged = MDMerger.merge(base, ext);

    assertThat(merged.findChild(extUri))
      .get()
      .extracting(MD::getMdoReference)
      .isEqualTo(MdoReference.create("CommonModule.ПростойОбщийМодуль"));
    assertThat(merged.getModuleTypeByURI(extUri)).isEqualTo(ModuleType.CommonModule);

    assertThat(merged.findCommonModule("ПростойОбщийМодуль").orElseThrow().getModules())
      .extracting(Module::getUri)
      .containsExactlyInAnyOrder(baseUri, extUri);
  }

  @ParameterizedTest
  @CsvSource(
    {
      "false, mdclasses, mdclasses_ext",
      "true, mdclasses, mdclasses_ext"
    }
  )
  void testMergeDoesNotAddPhantomCommonModuleUri(ArgumentsAccessor argumentsAccessor) {
    var isEDT = argumentsAccessor.getBoolean(0);
    var basePack = argumentsAccessor.getString(1);
    var extPack = argumentsAccessor.getString(2);

    var settings = MDCReadSettings.DEFAULT;
    var base = (Configuration) MDClasses.createConfigurations(basePath(isEDT, basePack), settings).stream()
      .filter(Configuration.class::isInstance)
      .findFirst().orElseThrow();
    var ext = (ConfigurationExtension) MDClasses.createConfigurations(basePath(isEDT, extPack), settings).stream()
      .filter(ConfigurationExtension.class::isInstance)
      .findFirst().orElseThrow();

    var moduleName = "ОбщийМодульВызовСервера";
    var extUri = ext.findCommonModule(moduleName).orElseThrow().getUri();
    var baseUri = base.findCommonModule(moduleName).orElseThrow().getUri();

    var merged = MDMerger.merge(base, ext);

    assertThat(merged.findCommonModule(moduleName).orElseThrow().getModules())
      .extracting(Module::getUri)
      .containsExactly(baseUri)
      .doesNotContain(extUri);
  }

  /**
   * Защита «обнови расширение → переслей»: MDMerger.merge строит результат через
   * cf.toBuilder(); кэш-поля Configuration (final с инициализаторами, без
   * @Builder.Default) в билдер не попадают — у результата слияния кэши всегда
   * свежие по construction. Тест фиксирует: после ext.update() результат слияния
   * и его производные кэши согласованы со свежими данными расширения.
   */
  @ParameterizedTest
  @CsvSource(
    {
      "false, mdclasses, mdclasses_ext",
      "true, mdclasses, mdclasses_ext"
    }
  )
  void testMergeAfterExtensionUpdateUsesFreshData(ArgumentsAccessor argumentsAccessor,
                                                  @TempDir Path tempDir) throws IOException {
    var isEDT = argumentsAccessor.getBoolean(0);
    var basePack = argumentsAccessor.getString(1);
    var extPack = argumentsAccessor.getString(2);

    // Копии фикстур в @TempDir — мутации ФС только на копиях
    var baseRoot = tempDir.resolve("base");
    var extRoot = tempDir.resolve("ext");
    PathUtils.copyDirectory(basePath(isEDT, basePack), baseRoot);
    PathUtils.copyDirectory(basePath(isEDT, extPack), extRoot);

    var settings = MDCReadSettings.TRACK_CHANGES;
    var base = (Configuration) MDClasses.createConfigurations(baseRoot, settings).stream()
      .filter(Configuration.class::isInstance)
      .findFirst().orElseThrow();
    var ext = (ConfigurationExtension) MDClasses.createConfigurations(extRoot, settings).stream()
      .filter(ConfigurationExtension.class::isInstance)
      .findFirst().orElseThrow();

    // Справочник2 добавляется расширением — его изменение детерминированно видно в слиянии.
    // Мутация меняет размер файла (25 → 125): маркер SourceState (mtime+size) расходится
    // гарантированно, даже если ФС не успела зафиксировать новый mtime в тот же тик
    var extCatalog2Before = ext.findCatalog(catalog -> "Справочник2".equals(catalog.getName())).orElseThrow();
    assertThat(extCatalog2Before.getDescriptionLength()).isEqualTo(25);

    var objectFile = isEDT
      ? extRoot.resolve("src").resolve("Catalogs").resolve("Справочник2").resolve("Справочник2.mdo")
      : extRoot.resolve("src").resolve("cf").resolve("Catalogs").resolve("Справочник2.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<DescriptionLength>25</DescriptionLength>", "<DescriptionLength>125</DescriptionLength>")
      .replace("<descriptionLength>25</descriptionLength>", "<descriptionLength>125</descriptionLength>"));

    // Обновление расширения: отчёт не пуст (есть RELOADED), данные перечитаны.
    // Kind в отчёте недоступен из пакета reader (UpdateReport.Change — package-private),
    // поэтому свежесть данных проверяется напрямую ниже
    var report = ext.update();
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).as("Изменение файла объекта зафиксировано в отчёте").isNotEmpty();

    var extCatalog2 = ext.findCatalog(catalog -> "Справочник2".equals(catalog.getName())).orElseThrow();
    assertThat(extCatalog2).isNotSameAs(extCatalog2Before);
    assertThat(extCatalog2.getDescriptionLength()).isEqualTo(125);

    // Слияние после обновления расширения
    var merged = MDMerger.merge(base, ext);

    // типизированный список результата содержит свежее значение объекта расширения
    var mergedCatalog2 = merged.findCatalog(catalog -> "Справочник2".equals(catalog.getName())).orElseThrow();
    assertThat(mergedCatalog2.getDescriptionLength()).isEqualTo(125);

    // Кэши результата свежие: согласованы с изменением, а не унаследованы от источников
    var catalog2Ref = MdoReference.create(MDOType.CATALOG, "Справочник2");
    var foundByRef = merged.findChild(catalog2Ref).orElseThrow();
    assertThat(foundByRef)
      .as("Поиск по ссылке через кэш детей отдаёт свежий объект расширения")
      .isSameAs(mergedCatalog2);
    assertThat(((Catalog) foundByRef).getDescriptionLength()).isEqualTo(125);

    var plainCatalog2 = merged.getPlainChildren().stream()
      .filter(child -> catalog2Ref.equals(child.getMdoReference()))
      .findFirst().orElseThrow();
    assertThat(plainCatalog2)
      .as("Плоский список дочерних объектов содержит тот же свежий объект расширения")
      .isSameAs(mergedCatalog2);
  }

  @Test
  void mergeFormDataKeepsBaseWhenExtensionEmpty() {
    var baseData = ManagedFormData.builder()
      .addEventHandlers(FormEventHandler.create("OnOpen", "ПриОткрытии"))
      .addElements(FormField.builder().name("Поле").build())
      .build();
    var extData = EmptyFormData.EMPTY;

    var merged = merge(baseData, extData);
    assertThat(merged).isSameAs(baseData);
  }

  @Test
  void mergeFormDataUsesExtensionWhenBaseEmpty() {
    var baseData = EmptyFormData.EMPTY;
    var extData = ManagedFormData.builder()
      .addEventHandlers(FormEventHandler.create("OnOpen", "ПриОткрытии"))
      .build();

    var merged = merge(baseData, extData);
    assertThat(merged).isSameAs(extData);
  }

  @Test
  void mergeFormDataMergesFormAndElementHandlers() {
    var baseData = ManagedFormData.builder()
      .addEventHandlers(FormEventHandler.create("OnOpen", "ПриОткрытии"))
      .addElements(FormField.builder()
        .name("Наименование")
        .addEventHandlers(FormEventHandler.create("OnChange", "ПриИзменении"))
        .build())
      .build();
    var extData = ManagedFormData.builder()
      .addEventHandlers(FormEventHandler.create("BeforeClose", "ПередЗакрытием"))
      .addElements(FormField.builder()
        .name("наименование")
        .addEventHandlers(FormEventHandler.create("StartChoice", "НачалоВыбора"))
        .build())
      .build();

    var merged = merge(baseData, extData);
    assertThat(merged.getEventHandlers())
      .contains(
        FormEventHandler.create("OnOpen", "ПриОткрытии"),
        FormEventHandler.create("BeforeClose", "ПередЗакрытием"));
    assertThat(merged.getPlainEventHandlers())
      .containsKeys("Наименование.OnChange", "Наименование.StartChoice", "Form.OnOpen", "Form.BeforeClose");
  }


  @Test
  void mergeFormDataReturnsBaseWhenNoChanges() {
    var handler = FormEventHandler.create("OnOpen", "ПриОткрытии");
    var baseData = ManagedFormData.builder()
      .addEventHandlers(handler)
      .addElements(FormField.builder().name("Поле").addEventHandlers(handler).build())
      .build();
    var extData = ManagedFormData.builder()
      .addEventHandlers(handler)
      .addElements(FormField.builder().name("Поле").addEventHandlers(handler).build())
      .build();

    assertThat(merge(baseData, extData)).isSameAs(baseData);
  }

  @Test
  void mergeFormDataSkipsUnnamedAndUnknownElements() {
    var baseData = ManagedFormData.builder()
      .addElements(FormField.builder().name("").addEventHandlers(FormEventHandler.create("OnChange", "A")).build())
      .addElements(FormUnknown.builder().name("X").build())
      .build();
    var extData = ManagedFormData.builder()
      .addElements(FormField.builder().name("").addEventHandlers(FormEventHandler.create("OnChange", "B")).build())
      .addElements(FormField.builder().name("X").addEventHandlers(FormEventHandler.create("OnChange", "B")).build())
      .build();

    var merged = (ManagedFormData) merge(baseData, extData);
    assertThat(merged.getPlainEventHandlers()).containsKey("X.OnChange");
  }

  @Test
  void mergeFormDataRebuildsDifferentElementKinds() {
    var baseData = ManagedFormData.builder()
      .addElements(FormGroup.builder().name("Группа").addElements(FormField.builder().name("Поле1").build()).build())
      .addElements(FormTable.builder().name("Таблица")
        .addElements(FormField.builder().name("Колонка").build()).build())
      .addElements(FormButton.builder().name("Кнопка").build())
      .addElements(FormDecoration.builder().name("Декорация").build())
      .addElements(FormExtendedTooltip.builder().name("Подсказка").build())
      .addElements(FormAddition.builder().name("Дополнение")
        .addElements(FormField.builder().name("ВнутриДополнения").build()).build())
      .addElements(FormContextMenu.builder().name("Меню")
        .addElements(FormButton.builder().name("КнопкаМеню").build()).build())
      .build();
    var extData = ManagedFormData.builder()
      .addElements(FormGroup.builder().name("Группа").addEventHandlers(FormEventHandler.create("OnChange", "Г")).build())
      .addElements(FormTable.builder().name("Таблица")
        .addEventHandlers(FormEventHandler.create("OnActivateRow", "Т")).build())
      .addElements(FormButton.builder().name("Кнопка")
        .addEventHandlers(FormEventHandler.create("Click", "К")).build())
      .addElements(FormDecoration.builder().name("Декорация")
        .addEventHandlers(FormEventHandler.create("Click", "Д")).build())
      .addElements(FormExtendedTooltip.builder().name("Подсказка")
        .addEventHandlers(FormEventHandler.create("OnChange", "П")).build())
      .addElements(FormAddition.builder().name("Дополнение")
        .addElements(FormField.builder().name("ВнутриДополнения").addEventHandlers(FormEventHandler.create("OnChange", "ВД")).build()).build())
      .addElements(FormContextMenu.builder().name("Меню")
        .addElements(FormButton.builder().name("КнопкаМеню")
          .addEventHandlers(FormEventHandler.create("Click", "КМ")).build()).build())
      .build();

    var merged = (ManagedFormData) merge(baseData, extData);
    assertThat(merged.getPlainEventHandlers()).containsKeys(
      "Группа.OnChange", "Таблица.OnActivateRow", "Кнопка.Click", "Декорация.Click",
      "Подсказка.OnChange", "ВнутриДополнения.OnChange", "КнопкаМеню.Click");
  }

  @Test
  void mergeFormPreservesUnchangedForm() {
    var base = com.github._1c_syntax.bsl.mdo.CommonForm.builder()
      .name("Форма").uuid("00000000-0000-0000-0000-000000000001")
      .mdoReference(MdoReference.create("CommonForm.Форма"))
      .data(ManagedFormData.builder().addEventHandlers(FormEventHandler.create("OnOpen", "A")).build())
      .build();
    var ext = com.github._1c_syntax.bsl.mdo.CommonForm.builder()
      .name("Форма").uuid("00000000-0000-0000-0000-000000000001")
      .mdoReference(MdoReference.create("CommonForm.Форма"))
      .data(ManagedFormData.builder().addEventHandlers(FormEventHandler.create("OnOpen", "A")).build())
      .build();

    assertThat(MDMerger.mergeForm(base, ext)).isSameAs(base);
  }

  @Test
  void mergeFormDataReturnsBaseForNonManagedExt() {
    FormData nonManaged = new FormData() {
      @Override
      public boolean isEmpty() { return false; }
      @Override
      public java.util.List<FormElement> getElements() { return java.util.List.of(); }
    };
    var base = ManagedFormData.builder().addEventHandlers(FormEventHandler.create("OnOpen", "A")).build();
    assertThat(merge(base, nonManaged)).isSameAs(base);
  }

  @Test
  void mergeFormDataHandlesNullAndEmptyNames() {
    var baseData = ManagedFormData.builder()
      .addElements(FormField.builder().name("Поле").build())
      .build();
    var extData = ManagedFormData.builder()
      .addElements(FormField.builder().name("").addEventHandlers(FormEventHandler.create("OnChange", "A")).build())
      .addElements(FormField.builder().name("Поле").addEventHandlers(FormEventHandler.create("OnChange", "B")).build())
      .build();
    var merged = (ManagedFormData) merge(baseData, extData);
    assertThat(merged.getPlainEventHandlers()).containsKey("Поле.OnChange");
  }

  @Test
  void mergeFormDataReturnsBaseWhenElementUnchanged() {
    var baseData = ManagedFormData.builder()
      .addElements(FormField.builder().name("Поле").addEventHandlers(FormEventHandler.create("OnChange", "A")).build())
      .build();
    var extData = ManagedFormData.builder()
      .addElements(FormField.builder().name("Другое").addEventHandlers(FormEventHandler.create("OnChange", "B")).build())
      .build();
    assertThat(merge(baseData, extData)).isSameAs(baseData);
  }

  @Test
  void mergeFormDataHandlesBaseNonManagedExtManaged() {
    FormData baseNonManaged = new FormData() {
      @Override
      public boolean isEmpty() { return false; }
    };
    var ext = ManagedFormData.builder().addEventHandlers(FormEventHandler.create("OnOpen", "A")).build();
    assertThat(merge(baseNonManaged, ext)).isSameAs(baseNonManaged);
  }

  @Test
  void mergeFormDataSkipsElementWithoutHandlerOwner() {
    var baseData = ManagedFormData.builder()
      .addElements(FormAddition.builder().name("Дополнение").build())
      .build();
    var extData = ManagedFormData.builder()
      .addElements(FormAddition.builder().name("Дополнение").build())
      .build();
    assertThat(merge(baseData, extData)).isSameAs(baseData);
  }

  @Test
  void mergeFormDataIgnoresSameHandler() {
    var handler = FormEventHandler.create("OnOpen", "ПриОткрытии");
    var baseData = ManagedFormData.builder().addEventHandlers(handler).build();
    var extData = ManagedFormData.builder().addEventHandlers(handler).build();
    assertThat(merge(baseData, extData)).isSameAs(baseData);
  }

  @Test
  void mergeFormDataDoesNotAddSecondHandlerForSameEvent() {
    var baseData = ManagedFormData.builder()
      .addEventHandlers(FormEventHandler.create("OnOpen", "ПриОткрытииБаза"))
      .build();
    var extData = ManagedFormData.builder()
      .addEventHandlers(FormEventHandler.create("OnOpen", "ПриОткрытииРасш"))
      .build();

    var merged = (ManagedFormData) merge(baseData, extData);
    assertThat(merged.getEventHandlers())
      .containsExactly(FormEventHandler.create("OnOpen", "ПриОткрытииБаза"));
    assertThat(merged.getPlainEventHandlers().get("Form.OnOpen").handler())
      .isEqualTo("ПриОткрытииБаза");
  }

  @Test
  void mergeFormDataHandlesUnknownElementTypeAndNoExtMatch() {
    var unknown = FormUnknown.builder()
      .name("Неизвестный")
      .addEventHandlers(FormEventHandler.create("OnChange", "A"))
      .build();
    var baseData = ManagedFormData.builder().addElements(unknown).build();
    var extData = ManagedFormData.builder()
      .addElements(FormUnknown.builder().name("Другой").build())
      .build();
    assertThat(merge(baseData, extData)).isSameAs(baseData);
  }

  @Test
  void mergeFormDataHandlesChildrenOwnerWithoutHandlerOwner() {
    var baseData = ManagedFormData.builder()
      .addElements(FormAddition.builder()
        .name("Дополнение")
        .addElements(FormField.builder().name("Внутри").addEventHandlers(FormEventHandler.create("OnChange", "A")).build())
        .build())
      .build();
    var extData = ManagedFormData.builder()
      .addElements(FormAddition.builder()
        .name("Дополнение")
        .addElements(FormField.builder().name("Внутри").addEventHandlers(FormEventHandler.create("StartChoice", "B")).build())
        .build())
      .build();

    var merged = (ManagedFormData) merge(baseData, extData);
    assertThat(merged.getPlainEventHandlers()).containsKeys("Внутри.OnChange", "Внутри.StartChoice");
  }

  private static FormData merge(FormData baseData,
                                FormData extData) {
    var base = CommonForm.builder()
      .name("Форма")
      .uuid("00000000-0000-0000-0000-000000000001")
      .mdoReference(MdoReference.create("CommonForm.Форма"))
      .data(baseData)
      .build();
    var ext = CommonForm.builder()
      .name("Форма")
      .uuid("00000000-0000-0000-0000-000000000001")
      .mdoReference(MdoReference.create("CommonForm.Форма"))
      .data(extData)
      .build();
    return MDMerger.mergeForm(base, ext).getData();
  }
}
