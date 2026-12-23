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

import com.github._1c_syntax.bsl.types.ConfigurationSource;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompositionReaderTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");

  private static final Path EDT_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "mdclasses", "configuration");

  @Test
  void detectsDesignerFormatAndCompositionFile(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);

    // when
    var reader = CompositionReader.of(root);

    // then
    assertThat(reader.getConfigurationSource()).isEqualTo(ConfigurationSource.DESIGNER);
    var normalizedRoot = root.toAbsolutePath().normalize();
    assertThat(reader.getRoot()).isEqualTo(normalizedRoot);
    assertThat(reader.getConfigurationFilePath()).isEqualTo(normalizedRoot.resolve("Configuration.xml"));
  }

  @Test
  void readsCompositionInSourceOrder(@TempDir Path tempDir) throws IOException {
    // given
    var reader = CompositionReader.of(copyDesignerFixture(tempDir));

    // when
    var composition = reader.readComposition();

    // then
    assertThat(composition).isNotEmpty();
    assertThat(composition)
      .extracting(CompositionReader.Entry::fullName)
      .containsExactly(
        "Language.Русский",
        "Language.Албанский",
        "Language.Японский",
        "Subsystem.ПерваяПодсистема",
        "Subsystem.ВтораяПодсистема",
        "StyleItem.ЭлементСтиля1",
        "Style.Стиль",
        "CommonPicture.ОбщаяКартинка1",
        "SessionParameter.ПараметрСеанса1",
        "Role.Роль1",
        "CommonTemplate.Active",
        "CommonTemplate.HTML",
        "CommonTemplate.ВнешняяКомпонента",
        "CommonTemplate.ГеографическаяСхема",
        "CommonTemplate.ГрафическаяСхема",
        "CommonTemplate.ДвоичныеДанные",
        "CommonTemplate.МакетОформления",
        "CommonTemplate.СКД",
        "CommonTemplate.ТабличныйДокумент",
        "CommonTemplate.ТекстовыйДокумент",
        "FilterCriterion.КритерийОтбора1",
        "CommonModule.ПростойОбщийМодуль",
        "CommonModule.ГлобальныйОбщийМодуль",
        "CommonModule.ОбщийМодульВызовСервера",
        "CommonModule.ОбщийМодульПовтИспВызов",
        "CommonModule.ОбщийМодульПовтИспСеанс",
        "CommonModule.ОбщийМодульПолныйеПрава",
        "CommonAttribute.ОбщийРеквизит1",
        "ExchangePlan.ПланОбмена1",
        "XDTOPackage.ПакетXDTO1",
        "WebService.WebСервис1",
        "HTTPService.HTTPСервис1",
        "WSReference.WSСсылка",
        "EventSubscription.ПодпискаНаСобытие1",
        "ScheduledJob.РегламентноеЗадание1",
        "SettingsStorage.ХранилищеНастроек1",
        "FunctionalOption.ФункциональнаяОпция1",
        "FunctionalOptionsParameter.ПараметрФункциональныхОпций",
        "DefinedType.ОпределяемыйТип1",
        "CommonCommand.ОбщаяКоманда1",
        "CommandGroup.ГруппаКоманд1",
        "Constant.Константа1",
        "CommonForm.Форма",
        "Catalog.Справочник1",
        "Document.Документ1",
        "DocumentNumerator.НумераторДокументов1",
        "Sequence.Последовательность1",
        "DocumentJournal.ЖурналДокументов1",
        "Enum.Перечисление1",
        "Report.Отчет1",
        "DataProcessor.Обработка1",
        "InformationRegister.РегистрСведений1",
        "InformationRegister.РегистрСведений2",
        "AccumulationRegister.РегистрНакопления1",
        "ChartOfCharacteristicTypes.ПланВидовХарактеристик1",
        "ChartOfAccounts.ПланСчетов1",
        "AccountingRegister.РегистрБухгалтерии1",
        "ChartOfCalculationTypes.ПланВидовРасчета1",
        "CalculationRegister.РегистрРасчета1",
        "BusinessProcess.БизнесПроцесс1",
        "Task.Задача1",
        "Interface.Интерфейс1",
        "Interface.Интерфейс2",
        "ExternalDataSource.ТекущаяСУБД"
      );
  }

  @Test
  void entryTypeAndNameComeFromSourceTagAndText(@TempDir Path tempDir) throws IOException {
    // given
    var reader = CompositionReader.of(copyDesignerFixture(tempDir));

    // when
    var composition = reader.readComposition();

    // then
    var first = composition.getFirst();
    assertThat(first.type()).isEqualTo(MDOType.LANGUAGE);
    assertThat(first.name()).isEqualTo("Русский");
    assertThat(first.fullName()).isEqualTo("Language.Русский");

    var catalogEntry = composition.stream()
      .filter(entry -> "Справочник1".equals(entry.name()))
      .findFirst();
    assertThat(catalogEntry)
      .hasValueSatisfying(entry -> {
        assertThat(entry.type()).isEqualTo(MDOType.CATALOG);
        assertThat(entry.name()).isEqualTo("Справочник1");
        assertThat(entry.fullName()).isEqualTo("Catalog.Справочник1");
      });
  }

  @Test
  void detectsEdtFormatAndCompositionFile(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyEdtFixture(tempDir);

    // when
    var reader = CompositionReader.of(root);

    // then
    assertThat(reader.getConfigurationSource()).isEqualTo(ConfigurationSource.EDT);
    var normalizedRoot = root.toAbsolutePath().normalize();
    assertThat(reader.getRoot()).isEqualTo(normalizedRoot);
    assertThat(reader.getConfigurationFilePath())
      .isEqualTo(normalizedRoot.resolve("src").resolve("Configuration").resolve("Configuration.mdo"));
  }

  @Test
  void emptyCompositionForUnknownRoot(@TempDir Path tempDir) {
    // given
    var root = tempDir.resolve("unknown");

    // when
    var reader = CompositionReader.of(root);

    // then
    assertThat(reader.getConfigurationSource()).isEqualTo(ConfigurationSource.EMPTY);
    assertThat(reader.readComposition()).isEmpty();
    assertThat(reader.compositionFullNames()).isEmpty();
    assertThat(reader.ownerOf(root.resolve("Catalogs").resolve("Справочник1").resolve("Справочник1.xml")))
      .isEmpty();
  }

  /**
   * Список дочерних в edt-фикстуре — повторяющиеся прямые дочерние элементы корня
   * {@code <mdclass:Configuration>} с полными именами; порядок записей в составе
   * совпадает с порядком узлов в {@code Configuration.mdo}.
   * Вложенный узел {@code <languages>} (с {@code uuid} и вложенным содержимым) —
   * исключение из правила «полное имя в тексте узла»: имя вычленяется из дочернего
   * узла {@code <name>} отдельной веткой конвертера и форматируется как
   * «Language.<имя>» — единый с Конфигуратором формат
   */
  @Test
  void readsEdtCompositionInSourceOrder(@TempDir Path tempDir) throws IOException {
    // given
    var reader = CompositionReader.of(copyEdtFixture(tempDir));

    // when
    var composition = reader.readComposition();

    // then
    assertThat(composition).isNotEmpty();
    assertThat(composition)
      .extracting(CompositionReader.Entry::fullName)
      .containsExactly(
        "Language.Русский",
        "Language.Албанский",
        "Language.Японский",
        "Subsystem.ПерваяПодсистема",
        "Subsystem.ВтораяПодсистема",
        "StyleItem.ЭлементСтиля1",
        "Style.Стиль",
        "CommonPicture.ОбщаяКартинка1",
        "Interface.Интерфейс1",
        "Interface.Интерфейс2",
        "SessionParameter.ПараметрСеанса1",
        "Role.Роль1",
        "CommonTemplate.Active",
        "CommonTemplate.HTML",
        "CommonTemplate.ВнешняяКомпонента",
        "CommonTemplate.ГеографическаяСхема",
        "CommonTemplate.ГрафическаяСхема",
        "CommonTemplate.ДвоичныеДанные",
        "CommonTemplate.МакетОформления",
        "CommonTemplate.СКД",
        "CommonTemplate.ТабличныйДокумент",
        "CommonTemplate.ТекстовыйДокумент",
        "FilterCriterion.КритерийОтбора1",
        "CommonModule.ПростойОбщийМодуль",
        "CommonModule.ГлобальныйОбщийМодуль",
        "CommonModule.ОбщийМодульВызовСервера",
        "CommonModule.ОбщийМодульПовтИспВызов",
        "CommonModule.ОбщийМодульПовтИспСеанс",
        "CommonModule.ОбщийМодульПолныйеПрава",
        "CommonAttribute.ОбщийРеквизит1",
        "ExchangePlan.ПланОбмена1",
        "XDTOPackage.ПакетXDTO1",
        "WebService.WebСервис1",
        "HTTPService.HTTPСервис1",
        "WSReference.WSСсылка",
        "EventSubscription.ПодпискаНаСобытие1",
        "ScheduledJob.РегламентноеЗадание1",
        "SettingsStorage.ХранилищеНастроек1",
        "FunctionalOption.ФункциональнаяОпция1",
        "FunctionalOptionsParameter.ПараметрФункциональныхОпций",
        "DefinedType.ОпределяемыйТип1",
        "CommonCommand.ОбщаяКоманда1",
        "CommandGroup.ГруппаКоманд1",
        "Constant.Константа1",
        "CommonForm.Форма",
        "Catalog.Справочник1",
        "Document.Документ1",
        "DocumentNumerator.НумераторДокументов1",
        "Sequence.Последовательность1",
        "DocumentJournal.ЖурналДокументов1",
        "Enum.Перечисление1",
        "Report.Отчет1",
        "DataProcessor.Обработка1",
        "InformationRegister.РегистрСведений1",
        "InformationRegister.РегистрСведений2",
        "AccumulationRegister.РегистрНакопления1",
        "ChartOfCharacteristicTypes.ПланВидовХарактеристик1",
        "ChartOfAccounts.ПланСчетов1",
        "AccountingRegister.РегистрБухгалтерии1",
        "ChartOfCalculationTypes.ПланВидовРасчета1",
        "CalculationRegister.РегистрРасчета1",
        "BusinessProcess.БизнесПроцесс1",
        "Task.Задача1",
        "ExternalDataSource.ТекущаяСУБД"
      );
  }

  @Test
  void edtEntryTypeAndNameComeFromFullName(@TempDir Path tempDir) throws IOException {
    // given
    var reader = CompositionReader.of(copyEdtFixture(tempDir));

    // when
    var composition = reader.readComposition();

    // then
    var first = composition.getFirst();
    assertThat(first.type()).isEqualTo(MDOType.LANGUAGE);
    assertThat(first.type().groupName()).isEqualTo("Languages");
    assertThat(first.name()).isEqualTo("Русский");
    assertThat(first.fullName()).isEqualTo("Language.Русский");

    var subsystem = composition.stream()
      .filter(entry -> "Subsystem.ПерваяПодсистема".equals(entry.fullName()))
      .findFirst()
      .orElseThrow();
    assertThat(subsystem.type()).isEqualTo(MDOType.SUBSYSTEM);
    assertThat(subsystem.type().groupName()).isEqualTo("Subsystems");

    var catalogEntry = composition.stream()
      .filter(entry -> "Справочник1".equals(entry.name()))
      .findFirst();
    assertThat(catalogEntry)
      .hasValueSatisfying(entry -> {
        assertThat(entry.type()).isEqualTo(MDOType.CATALOG);
        assertThat(entry.type().groupName()).isEqualTo("Catalogs");
        assertThat(entry.name()).isEqualTo("Справочник1");
        assertThat(entry.fullName()).isEqualTo("Catalog.Справочник1");
      });

    // у каждой записи полное имя = nameEn() типа + "." + имя (имя — часть после точки)
    assertThat(composition)
      .allSatisfy(entry ->
        assertThat(entry.fullName()).isEqualTo(entry.type().nameEn() + "." + entry.name()));
  }

  @Test
  void objectFilePathForEdtEntry(@TempDir Path tempDir) throws IOException {
    // given
    var reader = CompositionReader.of(copyEdtFixture(tempDir));
    var catalogEntry = findCatalogEntry(reader);

    // when
    var objectFile = reader.objectFilePath(catalogEntry);

    // then
    assertThat(objectFile)
      .isEqualTo(reader.getRoot().resolve("src").resolve("Catalogs")
        .resolve("Справочник1").resolve("Справочник1.mdo"));
  }

  @Test
  void objectFilePathForDesignerEntry(@TempDir Path tempDir) throws IOException {
    // given
    var reader = CompositionReader.of(copyDesignerFixture(tempDir));
    var catalogEntry = findCatalogEntry(reader);

    // when
    var objectFile = reader.objectFilePath(catalogEntry);

    // then
    assertThat(objectFile)
      .isEqualTo(reader.getRoot().resolve("Catalogs").resolve("Справочник1.xml"));
  }

  @Test
  void ownerOfObjectFileReturnsItsReference(@TempDir Path tempDir) throws IOException {
    var expected = MdoReference.create(MDOType.CATALOG, "Справочник1");

    // edt: файл описания объекта
    var edtReader = CompositionReader.of(copyEdtFixture(tempDir));
    var edtCatalogEntry = findCatalogEntry(edtReader);
    assertThat(edtReader.ownerOf(edtReader.objectFilePath(edtCatalogEntry)))
      .contains(expected);

    // designer: файл описания объекта
    var designerReader = CompositionReader.of(copyDesignerFixture(tempDir));
    var designerCatalogEntry = findCatalogEntry(designerReader);
    assertThat(designerReader.ownerOf(designerReader.objectFilePath(designerCatalogEntry)))
      .contains(expected);
  }

  @Test
  void ownerOfModuleInsideObjectDirReturnsNearestObjectAncestor(@TempDir Path tempDir) throws IOException {
    var expected = MdoReference.create(MDOType.CATALOG, "Справочник1");

    // designer: Ext-модуль внутри папки объекта (файл есть в фикстуре)
    var designerRoot = copyDesignerFixture(tempDir);
    var designerReader = CompositionReader.of(designerRoot);
    var designerModule = designerRoot.resolve("Catalogs").resolve("Справочник1")
      .resolve("Ext").resolve("ManagerModule.bsl");
    assertThat(designerReader.ownerOf(designerModule)).contains(expected);

    // edt: в фикстуре у объекта нет папки Ext — создаём её и файл в копии @TempDir
    var edtRoot = copyEdtFixture(tempDir);
    var edtObjectDir = edtRoot.resolve("src").resolve("Catalogs").resolve("Справочник1");
    var edtExtDir = edtObjectDir.resolve("Ext");
    Files.createDirectories(edtExtDir);
    Files.writeString(edtExtDir.resolve("ObjectModuleExt.bsl"), "// модуль");
    var edtReader = CompositionReader.of(edtRoot);
    assertThat(edtReader.ownerOf(edtExtDir.resolve("ObjectModuleExt.bsl"))).contains(expected);
    // модуль, лежащий прямо в папке объекта (есть в фикстуре), — тот же владелец
    assertThat(edtReader.ownerOf(edtObjectDir.resolve("ObjectModule.bsl"))).contains(expected);
  }

  @Test
  void ownerOfEmptyForFilesOutsideObjects(@TempDir Path tempDir) throws IOException {
    var edtRoot = copyEdtFixture(tempDir);
    var edtReader = CompositionReader.of(edtRoot);

    // файл в корне, не принадлежащий ни одному объекту
    Files.writeString(edtRoot.resolve("readme.txt"), "readme");
    assertThat(edtReader.ownerOf(edtRoot.resolve("readme.txt"))).isEmpty();

    // файл в папке, не являющейся объектом (папка группы объектом не является)
    var foreignDir = edtRoot.resolve("src").resolve("Catalogs").resolve("ЧужойКаталог");
    Files.createDirectories(foreignDir);
    Files.writeString(foreignDir.resolve("file.txt"), "данные");
    assertThat(edtReader.ownerOf(foreignDir.resolve("file.txt"))).isEmpty();

    // файл вне корня конфигурации
    assertThat(edtReader.ownerOf(tempDir.resolve("outside.txt"))).isEmpty();
  }

  @Test
  void brokenDesignerConfigurationFileInterruptsWithException(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    Files.writeString(root.resolve("Configuration.xml"), "<MetaDataObject><Configuration><ChildObjects><CommonTemplate>");

    // when / then
    var reader = CompositionReader.of(root);
    assertThatThrownBy(reader::readComposition)
      .isInstanceOf(RuntimeException.class);
  }

  @Test
  void brokenEdtConfigurationFileInterruptsWithException(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyEdtFixture(tempDir);
    Files.writeString(root.resolve("src").resolve("Configuration").resolve("Configuration.mdo"),
      "<mdclass:Configuration><commonModules>Module.ТестовыйМодуль");

    // when / then
    var reader = CompositionReader.of(root);
    assertThatThrownBy(reader::readComposition)
      .isInstanceOf(RuntimeException.class);
  }

  private static CompositionReader.Entry findCatalogEntry(CompositionReader reader) {
    return reader.readComposition().stream()
      .filter(entry -> "Справочник1".equals(entry.name()))
      .findFirst()
      .orElseThrow();
  }

  private static Path copyDesignerFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("cf");
    PathUtils.copyDirectory(DESIGNER_CF_FIXTURE, root);
    return root;
  }

  private static Path copyEdtFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("cfg");
    PathUtils.copyDirectory(EDT_CF_FIXTURE, root);
    return root;
  }
}