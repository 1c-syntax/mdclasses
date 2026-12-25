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

import com.github._1c_syntax.bsl.mdo.children.ObjectForm;
import com.github._1c_syntax.bsl.mdo.storage.form.FormItem;
import com.github._1c_syntax.bsl.reader.MDOReader;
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
 * Публичные методы {@code ExternalDataProcessor.update()} / {@code update(Collection<Path>)}.
 * <p>
 * Сценарии симметричны {@code ExternalReportUpdateTest}: (a) мутация файла описания →
 * детект по маркерам, данные свежие, идентичность контейнера сохранена, кэши свежие;
 * (b) изменение и добавление файла дерева исходников → полное перечитывание;
 * (c) битый файл описания → ошибка в отчёте, контейнер нетронут; (d) без изменений →
 * пустой отчёт; (e) данные формы: строгой проверки нет — битый или отсутствующий
 * файл данных формы трактуется как пустая форма без ошибки (перечитывание ведёт
 * себя как первичное чтение), валидная мутация → свежие данные формы;
 * защитный случай контейнера без метаданных чтения; доверенный список путей.
 * <p>
 * Мутации ФС — только на копиях фикстур (designer epf / EDT external) в {@code @TempDir}.
 */
class ExternalDataProcessorUpdateTest {

  private static final Path DESIGNER_EXTERNAL_SRC =
    Path.of("src", "test", "resources", "ext", "designer", "external", "src");
  private static final Path EDT_EXTERNAL_SRC =
    Path.of("src", "test", "resources", "ext", "edt", "external", "src");

  private static final String OLD_NAME = "ТестоваяВнешняяОбработка";
  private static final String NEW_NAME = "ИзменённаяВнешняяОбработка";
  private static final String FORM_NAME = "Форма";

  // ==================== (a) мутация файла описания ====================

  @Test
  void updateDetectsDescriptionChangeByMarkersDesigner(@TempDir Path tempDir) throws IOException {
    // given: внешняя обработка из копии designer-фикстура; мутация имени в файле описания
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var descriptionFile = srcDir.resolve("epf").resolve(OLD_NAME + ".xml");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var identity = processor;
    var childrenBefore = processor.getChildren(); // прогрев кэша дочерних объектов
    assertThat(processor.getName()).isEqualTo(OLD_NAME);

    Files.writeString(descriptionFile, Files.readString(descriptionFile)
      .replace("<Name>" + OLD_NAME + "</Name>", "<Name>" + NEW_NAME + "</Name>"));

    // when: update() БЕЗ аргументов — детект по маркерам файла описания
    var updateReport = processor.update();

    // then: RELOADED контейнера, данные свежие
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(processorRef(NEW_NAME), UpdateReport.Kind.RELOADED));

    // и: идентичность контейнера сохранена
    assertThat(processor).isSameAs(identity);
    assertThat(processor.getName()).isEqualTo(NEW_NAME);
    assertThat(processor.getMdoReference()).isEqualTo(processorRef(NEW_NAME));

    // и: кэши свежие — производный список пересчитан (не прогретый экземпляр), состав согласован
    assertThat(processor.getChildren()).isNotSameAs(childrenBefore);
    assertThat(processor.getChildren()).hasSize(childrenBefore.size());
  }

  @Test
  void updateDetectsDescriptionChangeByMarkersEdt(@TempDir Path tempDir) throws IOException {
    // given: внешняя обработка из копии EDT-фикстура; мутация имени в файле описания
    var srcDir = copyFixture(EDT_EXTERNAL_SRC, tempDir);
    var descriptionFile = srcDir.resolve("ExternalDataProcessors")
      .resolve(OLD_NAME).resolve(OLD_NAME + ".mdo");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = processor.getChildren(); // прогрев кэша дочерних объектов
    assertThat(processor.getName()).isEqualTo(OLD_NAME);

    Files.writeString(descriptionFile, Files.readString(descriptionFile)
      .replace("<name>" + OLD_NAME + "</name>", "<name>" + NEW_NAME + "</name>"));

    // when
    var updateReport = processor.update();

    // then
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(processorRef(NEW_NAME), UpdateReport.Kind.RELOADED));
    assertThat(processor.getName()).isEqualTo(NEW_NAME);
    assertThat(processor.getMdoReference()).isEqualTo(processorRef(NEW_NAME));
    assertThat(processor.getChildren()).isNotSameAs(childrenBefore);
    assertThat(processor.getChildren()).hasSize(childrenBefore.size());
  }

  // ==================== (b) изменение и добавление файла дерева ====================

  @Test
  void updateReloadsFreshDataOnTreeFileChangeDesigner(@TempDir Path tempDir) throws IOException {
    // given: мутация данных формы в дереве источника (дочерний объект)
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("epf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var formsBefore = processor.getForms();

    var formDataFile = root.resolve(OLD_NAME)
      .resolve("Forms").resolve("Форма").resolve("Ext").resolve("Form.xml");
    Files.writeString(formDataFile, Files.readString(formDataFile)
      .replace("<Attribute name=\"Реквизит1\" id=\"2\">", "<Attribute name=\"Реквизит1Изменён\" id=\"2\">"));

    // when
    var updateReport = processor.update();

    // then: полное перечитывание — данные формы свежие
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(processorRef(OLD_NAME), UpdateReport.Kind.RELOADED));
    var freshForm = findForm(processor, "Форма");
    assertThat(freshForm.getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("Объект", "Реквизит1Изменён");
    // и: список форм — новый (данные скопированы из свежего чтения)
    assertThat(processor.getForms()).isNotSameAs(formsBefore);
  }

  @Test
  void updateReloadsFreshDataOnTreeFileChangeEdt(@TempDir Path tempDir) throws IOException {
    // given: мутация данных формы в дереве источника (дочерний объект)
    var srcDir = copyFixture(EDT_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("ExternalDataProcessors").resolve(OLD_NAME);
    var descriptionFile = root.resolve(OLD_NAME + ".mdo");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var formsBefore = processor.getForms();

    var formDataFile = root.resolve("Forms").resolve("Форма").resolve("Form.form");
    // фикстура EDT — CRLF: многострочная replacement-строка должна совпадать по байтам
    Files.writeString(formDataFile, Files.readString(formDataFile)
      .replace("  <attributes>\r\n    <name>Реквизит1</name>",
        "  <attributes>\r\n    <name>Реквизит1Изменён</name>"));

    // when
    var updateReport = processor.update();

    // then
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(processorRef(OLD_NAME), UpdateReport.Kind.RELOADED));
    var freshForm = findForm(processor, "Форма");
    assertThat(freshForm.getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("Объект", "Реквизит1Изменён");
    assertThat(processor.getForms()).isNotSameAs(formsBefore);
  }

  @Test
  void updateDetectsAddedTreeFileByFreshCaptureDesigner(@TempDir Path tempDir) throws IOException {
    // given: новый файл в дереве источника — в маркерах при чтении его нет
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("epf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);

    var newFile = root.resolve("НовыйМодуль.bsl");
    Files.writeString(newFile, "Процедура Тест()\nКонецПроцедуры");

    // when: свежий снимок маркеров обязан увидеть новый файл — расхождение карт маркеров
    var updateReport = processor.update();

    // then: перечитывание состоялось, маркер нового файла зафиксирован
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(processorRef(OLD_NAME), UpdateReport.Kind.RELOADED));
    assertThat(processor.getSourceState().getMarkers())
      .containsKey(processor.getSourceState().getRoot().resolve("НовыйМодуль.bsl"));
    // и: данные контейнера целы (имя не менялось)
    assertThat(processor.getName()).isEqualTo(OLD_NAME);
  }

  // ==================== (c) битый файл ====================

  @Test
  void updateWithBrokenDescriptionKeepsContainerUntouchedDesigner(@TempDir Path tempDir) throws IOException {
    // given: файл описания испорчен в невалидный XML
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var descriptionFile = srcDir.resolve("epf").resolve(OLD_NAME + ".xml");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var formsBefore = processor.getForms();
    Files.writeString(descriptionFile, "<MetaDataObject><ExternalDataProcessor><Name>unclosed");

    // Контракт ридера: на битом файле исключение не бросается — возвращается
    // разделяемый ExternalReport.EMPTY; для обработчика это чужой тип —
    // признак неудачи, а не данные для копирования
    assertThat(MDOReader.readExternalSource(descriptionFile, MDCReadSettings.SKIP_SUPPORT))
      .isSameAs(ExternalReport.EMPTY);

    // when
    var updateReport = processor.update();

    // then: ошибка в отчёте, контейнер нетронут
    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(updateReport.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(descriptionFile.toAbsolutePath().normalize());
      assertThat(error.mdoReference()).isEqualTo(processorRef(OLD_NAME));
      assertThat(error.message()).contains("Не удалось перечитать внешний источник");
    });
    assertThat(processor.getName()).isEqualTo(OLD_NAME);
    assertThat(processor.getForms()).isSameAs(formsBefore); // мутаций нет вовсе
  }

  @Test
  void updateWithBrokenDescriptionKeepsContainerUntouchedEdt(@TempDir Path tempDir) throws IOException {
    // given: файл описания EDT испорчен
    var srcDir = copyFixture(EDT_EXTERNAL_SRC, tempDir);
    var descriptionFile = srcDir.resolve("ExternalDataProcessors")
      .resolve(OLD_NAME).resolve(OLD_NAME + ".mdo");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var formsBefore = processor.getForms();
    Files.writeString(descriptionFile, "<mdclass:ExternalDataProcessor><name>unclosed");

    // Контракт ридера: EDT-ридер на битом файле тоже возвращает ExternalReport.EMPTY
    assertThat(MDOReader.readExternalSource(descriptionFile, MDCReadSettings.SKIP_SUPPORT))
      .isSameAs(ExternalReport.EMPTY);

    // when
    var updateReport = processor.update();

    // then
    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(processor.getName()).isEqualTo(OLD_NAME);
    assertThat(processor.getForms()).isSameAs(formsBefore);
  }

  @Test
  void updateWithBrokenCompositionFileInTreeKeepsContainerUntouched(@TempDir Path tempDir) throws IOException {
    // given: загрязнённое дерево исходников — невалидный Configuration.xml рядом
    // с дескриптором внешнего источника: capture строит карту «файл → владелец»
    // через CompositionReader, чтение битого состава бросает исключение —
    // оно не должно покидать обновление (контракт движка), ошибка — в отчёте
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("epf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var formsBefore = processor.getForms();
    Files.writeString(root.resolve("Configuration.xml"), "<MetaDataObject><Child>unclosed");

    // when
    var updateReport = processor.update();

    // then: ошибка в отчёте, контейнер нетронут
    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(updateReport.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(root.toAbsolutePath().normalize());
      assertThat(error.mdoReference()).isEqualTo(processorRef(OLD_NAME));
      assertThat(error.message()).contains("Не удалось прочитать дерево исходников контейнера");
    });
    assertThat(processor.getName()).isEqualTo(OLD_NAME);
    assertThat(processor.getForms()).isSameAs(formsBefore); // мутаций нет вовсе
  }

  // ==================== данные формы ====================

  // (1) битый файл данных формы -> перечитывание успешно, данные формы пустые
  // (строгой проверки нет: битая форма трактуется как пустая, как при первичном чтении)
  @Test
  void updateWithBrokenFormDataResultsInEmptyDataDesigner(@TempDir Path tempDir) throws IOException {
    // given: внешняя обработка из копии designer-фикстура; данные формы валидны
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("epf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var identity = processor;
    assertThat(findForm(processor, FORM_NAME).getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("Объект", "Реквизит1");

    // when: файл данных формы испорчен в невалидный XML (дочерний объект, не описание)
    var formDataFile = root.resolve(OLD_NAME)
      .resolve("Forms").resolve(FORM_NAME).resolve("Ext").resolve("Form.xml");
    Files.writeString(formDataFile, "<Form><Attribute name=\"Реквизит1\" id=\"2\">");

    // then: ошибки нет — перечитывание состоялось, данные формы пустые
    var updateReport = processor.update();

    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(processorRef(OLD_NAME), UpdateReport.Kind.RELOADED));
    // и: идентичность контейнера сохранена — данные скопированы из свежего чтения
    assertThat(processor).isSameAs(identity);
    assertThat(findForm(processor, FORM_NAME).getData().isEmpty()).isTrue();
  }

  // (2) легитимно отсутствующий файл данных формы -> успех, данные пустые
  @Test
  void updateWithAbsentFormDataSucceedsWithEmptyDataDesigner(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("epf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    assertThat(findForm(processor, FORM_NAME).getData().isEmpty()).isFalse();

    // when: файл данных формы исчез из дерева исходников (детект по маркерам)
    var formDataFile = root.resolve(OLD_NAME)
      .resolve("Forms").resolve(FORM_NAME).resolve("Ext").resolve("Form.xml");
    Files.delete(formDataFile);

    // then: перечитывание успешно, данные формы пустые (не ошибка)
    var updateReport = processor.update();

    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(findForm(processor, FORM_NAME).getData().isEmpty()).isTrue();
  }

  // (3) валидный файл данных формы -> данные обновлены
  @Test
  void updateWithValidFormDataReloadsDataDesigner(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("epf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);

    // when: валидная мутация данных формы в дереве источника
    var formDataFile = root.resolve(OLD_NAME)
      .resolve("Forms").resolve(FORM_NAME).resolve("Ext").resolve("Form.xml");
    Files.writeString(formDataFile, Files.readString(formDataFile)
      .replace("<Attribute name=\"Реквизит1\" id=\"2\">", "<Attribute name=\"Реквизит1Изменён\" id=\"2\">"));

    // then: перечитывание состоялось, данные формы свежие
    var updateReport = processor.update();

    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(findForm(processor, FORM_NAME).getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("Объект", "Реквизит1Изменён");
  }

  // (4) EDT: битый файл данных формы -> перечитывание успешно, данные формы пустые
  // (строгой проверки нет: битая форма трактуется как пустая, как при первичном чтении)
  @Test
  void updateWithBrokenFormDataResultsInEmptyDataEdt(@TempDir Path tempDir) throws IOException {
    // given: внешняя обработка из копии EDT-фикстура; данные формы валидны
    var srcDir = copyFixture(EDT_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("ExternalDataProcessors").resolve(OLD_NAME);
    var descriptionFile = root.resolve(OLD_NAME + ".mdo");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var identity = processor;
    assertThat(findForm(processor, FORM_NAME).getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("Объект", "Реквизит1");

    // when: файл данных формы испорчен в невалидный XML (дочерний объект, не описание)
    var formDataFile = root.resolve("Forms").resolve(FORM_NAME).resolve("Form.form");
    Files.writeString(formDataFile, "<form:Form><items><name>unclosed");

    // then: ошибки нет — перечитывание состоялось, данные формы пустые
    var updateReport = processor.update();

    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(processorRef(OLD_NAME), UpdateReport.Kind.RELOADED));
    // и: идентичность контейнера сохранена — данные скопированы из свежего чтения
    assertThat(processor).isSameAs(identity);
    assertThat(findForm(processor, FORM_NAME).getData().isEmpty()).isTrue();
  }

  // (5) EDT: легитимно отсутствующий файл данных формы -> успех, данные пустые
  @Test
  void updateWithAbsentFormDataSucceedsWithEmptyDataEdt(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(EDT_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("ExternalDataProcessors").resolve(OLD_NAME);
    var descriptionFile = root.resolve(OLD_NAME + ".mdo");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    assertThat(findForm(processor, FORM_NAME).getData().isEmpty()).isFalse();

    // when: файл данных формы исчез из дерева исходников (детект по маркерам)
    var formDataFile = root.resolve("Forms").resolve(FORM_NAME).resolve("Form.form");
    Files.delete(formDataFile);

    // then: перечитывание успешно, данные формы пустые (не ошибка)
    var updateReport = processor.update();

    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(findForm(processor, FORM_NAME).getData().isEmpty()).isTrue();
  }

  // (6) EDT: валидный файл данных формы -> данные обновлены
  @Test
  void updateWithValidFormDataReloadsDataEdt(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(EDT_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("ExternalDataProcessors").resolve(OLD_NAME);
    var descriptionFile = root.resolve(OLD_NAME + ".mdo");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);

    // when: валидная мутация данных формы в дереве источника
    var formDataFile = root.resolve("Forms").resolve(FORM_NAME).resolve("Form.form");
    // фикстура EDT — CRLF: многострочная replacement-строка должна совпадать по байтам
    Files.writeString(formDataFile, Files.readString(formDataFile)
      .replace("  <attributes>\r\n    <name>Реквизит1</name>",
        "  <attributes>\r\n    <name>Реквизит1Изменён</name>"));

    // then: перечитывание состоялось, данные формы свежие
    var updateReport = processor.update();

    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(findForm(processor, FORM_NAME).getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("Объект", "Реквизит1Изменён");
  }

  // ==================== (d) без изменений ====================

  @Test
  void updateWithoutChangesReturnsEmptyReport(@TempDir Path tempDir) throws IOException {
    // given: с момента чтения ничего не менялось
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var descriptionFile = srcDir.resolve("epf").resolve(OLD_NAME + ".xml");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var formsBefore = processor.getForms();

    // when
    var updateReport = processor.update();

    // then: пустой отчёт, модель не мутируется
    assertThat(updateReport.isEmpty()).isTrue();
    assertThat(processor.getForms()).isSameAs(formsBefore);

    // и: после мутации маркеры обновлены — повторный прогон пуст
    Files.writeString(descriptionFile, Files.readString(descriptionFile)
      .replace("<Name>" + OLD_NAME + "</Name>", "<Name>" + NEW_NAME + "</Name>"));
    var firstUpdate = processor.update();
    assertThat(firstUpdate.getChanges()).hasSize(1);
    var secondUpdate = processor.update();
    assertThat(secondUpdate.isEmpty()).isTrue();
  }

  // ==================== защитный случай ====================

  @Test
  void updateWithoutSourceStateReturnsErrorReportWithoutMutations() {
    // given: контейнер собран через builder — не читался с диска
    // (у ExternalDataProcessor нет пустышки (EMPTY) —
    // защитная проверка по sourceState == null достаточна)
    var built = ExternalDataProcessor.builder().name("Собранный").build();

    // when
    var updateReport = built.update();

    // then: отчёт с ошибкой, данные не мутированы
    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("не читался с диска"));
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(built.getName()).isEqualTo("Собранный");
  }

  // ==================== update(paths) — доверенный список ====================

  @Test
  void updateWithTrustedTreePathReloadsContainer(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("epf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);

    // when: явный путь в дереве источника
    var moduleFile = root.resolve(OLD_NAME).resolve("Ext").resolve("ObjectModule.bsl");
    var updateReport = processor.update(List.of(moduleFile));

    // then: перечитывание состоялось
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(processorRef(OLD_NAME), UpdateReport.Kind.RELOADED));
  }

  // ==================== helpers ====================

  private static MdoReference processorRef(String name) {
    return MdoReference.create(MDOType.EXTERNAL_DATA_PROCESSOR, name);
  }

  private static ObjectForm findForm(ExternalDataProcessor processor, String name) {
    return processor.getForms().stream()
      .filter(form -> name.equals(form.getName()))
      .findFirst()
      .orElseThrow();
  }

  private static Path copyFixture(Path fixture, Path tempDir) throws IOException {
    var target = tempDir.resolve("external-src");
    PathUtils.copyDirectory(fixture, target);
    return target;
  }
}
