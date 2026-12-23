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
 * Публичные методы {@code ExternalReport.update()} / {@code update(Collection<Path>)}.
 * <p>
 * Сценарии: (a) мутация файла описания → детект по маркерам, данные свежие,
 * идентичность контейнера сохранена, кэши свежие; (b) изменение и добавление
 * файла дерева исходников → полное перечитывание контейнера; (c) битый файл
 * описания → ошибка в отчёте, контейнер нетронут; (d) без изменений → пустой
 * отчёт; защитные случаи ({@link ExternalReport#EMPTY}, контейнер без метаданных
 * чтения); доверенный список путей ({@code update(paths)}).
 * <p>
 * Мутации ФС — только на копиях фикстур (designer erf / EDT external) в {@code @TempDir}.
 */
class ExternalReportUpdateTest {

  private static final Path DESIGNER_EXTERNAL_SRC =
    Path.of("src", "test", "resources", "ext", "designer", "external", "src");
  private static final Path EDT_EXTERNAL_SRC =
    Path.of("src", "test", "resources", "ext", "edt", "external", "src");

  private static final String OLD_NAME = "ТестовыйВнешнийОтчет";
  private static final String NEW_NAME = "ИзменённыйОтчет";

  // ==================== (a) мутация файла описания ====================

  @Test
  void updateDetectsDescriptionChangeByMarkersDesigner(@TempDir Path tempDir) throws IOException {
    // given: внешний отчет из копии designer-фикстура; мутация имени в файле описания
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var descriptionFile = srcDir.resolve("erf").resolve(OLD_NAME + ".xml");
    var report = (ExternalReport) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var identity = report;
    var childrenBefore = report.getChildren(); // прогрев кэша дочерних объектов
    assertThat(report.getName()).isEqualTo(OLD_NAME);

    Files.writeString(descriptionFile, Files.readString(descriptionFile)
      .replace("<Name>" + OLD_NAME + "</Name>", "<Name>" + NEW_NAME + "</Name>"));

    // when: update() БЕЗ аргументов — детект по маркерам файла описания
    var updateReport = report.update();

    // then: RELOADED контейнера, данные свежие
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(reportRef(NEW_NAME), UpdateReport.Kind.RELOADED));

    // и: идентичность контейнера сохранена
    assertThat(report).isSameAs(identity);
    assertThat(report.getName()).isEqualTo(NEW_NAME);
    assertThat(report.getMdoReference()).isEqualTo(reportRef(NEW_NAME));

    // и: кэши свежие — производный список пересчитан (не прогретый экземпляр), состав согласован
    assertThat(report.getChildren()).isNotSameAs(childrenBefore);
    assertThat(report.getChildren()).hasSize(childrenBefore.size());
  }

  @Test
  void updateDetectsDescriptionChangeByMarkersEdt(@TempDir Path tempDir) throws IOException {
    // given: внешний отчет из копии EDT-фикстура; мутация имени в файле описания
    var srcDir = copyFixture(EDT_EXTERNAL_SRC, tempDir);
    var descriptionFile = srcDir.resolve("ExternalReports")
      .resolve(OLD_NAME).resolve(OLD_NAME + ".mdo");
    var report = (ExternalReport) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = report.getChildren(); // прогрев кэша дочерних объектов
    assertThat(report.getName()).isEqualTo(OLD_NAME);

    Files.writeString(descriptionFile, Files.readString(descriptionFile)
      .replace("<name>" + OLD_NAME + "</name>", "<name>" + NEW_NAME + "</name>"));

    // when
    var updateReport = report.update();

    // then
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(reportRef(NEW_NAME), UpdateReport.Kind.RELOADED));
    assertThat(report.getName()).isEqualTo(NEW_NAME);
    assertThat(report.getMdoReference()).isEqualTo(reportRef(NEW_NAME));
    assertThat(report.getChildren()).isNotSameAs(childrenBefore);
    assertThat(report.getChildren()).hasSize(childrenBefore.size());
  }

  // ==================== (b) изменение и добавление файла дерева ====================

  @Test
  void updateReloadsFreshDataOnTreeFileChangeDesigner(@TempDir Path tempDir) throws IOException {
    // given: мутация данных формы в дереве источника (дочерний объект)
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("erf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var report = (ExternalReport) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var formsBefore = report.getForms();

    var formDataFile = root.resolve(OLD_NAME)
      .resolve("Forms").resolve("ФормаОтчета").resolve("Ext").resolve("Form.xml");
    Files.writeString(formDataFile, Files.readString(formDataFile)
      .replace("<Attribute name=\"Отчет\" id=\"1\">", "<Attribute name=\"ОтчетОбновлённый\" id=\"1\">"));

    // when
    var updateReport = report.update();

    // then: полное перечитывание — данные формы свежие
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(reportRef(OLD_NAME), UpdateReport.Kind.RELOADED));
    var freshForm = findForm(report, "ФормаОтчета");
    assertThat(freshForm.getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("ОтчетОбновлённый");
    // и: список форм — новый (данные скопированы из свежего чтения)
    assertThat(report.getForms()).isNotSameAs(formsBefore);
  }

  @Test
  void updateReloadsFreshDataOnTreeFileChangeEdt(@TempDir Path tempDir) throws IOException {
    // given: мутация данных формы в дереве источника (дочерний объект)
    var srcDir = copyFixture(EDT_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("ExternalReports").resolve(OLD_NAME);
    var descriptionFile = root.resolve(OLD_NAME + ".mdo");
    var report = (ExternalReport) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var formsBefore = report.getForms();

    var formDataFile = root.resolve("Forms").resolve("ФормаОтчета").resolve("Form.form");
    Files.writeString(formDataFile, Files.readString(formDataFile)
      .replace("<name>Отчет</name>", "<name>ОтчетОбновлённый</name>"));

    // when
    var updateReport = report.update();

    // then
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(reportRef(OLD_NAME), UpdateReport.Kind.RELOADED));
    var freshForm = findForm(report, "ФормаОтчета");
    assertThat(freshForm.getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("ОтчетОбновлённый");
    assertThat(report.getForms()).isNotSameAs(formsBefore);
  }

  @Test
  void updateDetectsAddedTreeFileByFreshCaptureDesigner(@TempDir Path tempDir) throws IOException {
    // given: новый файл в дереве источника — в маркерах при чтении его нет
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("erf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var report = (ExternalReport) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);

    var newFile = root.resolve("НовыйМодуль.bsl");
    Files.writeString(newFile, "Процедура Тест()\nКонецПроцедуры");

    // when: свежий снимок маркеров обязан увидеть новый файл — расхождение карт маркеров
    var updateReport = report.update();

    // then: перечитывание состоялось, маркер нового файла зафиксирован
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(reportRef(OLD_NAME), UpdateReport.Kind.RELOADED));
    assertThat(report.getSourceState().getMarkers())
      .containsKey(report.getSourceState().getRoot().resolve("НовыйМодуль.bsl"));
    // и: данные контейнера целы (имя не менялось)
    assertThat(report.getName()).isEqualTo(OLD_NAME);
  }

  // ==================== (c) битый файл ====================

  @Test
  void updateWithBrokenDescriptionKeepsContainerUntouchedDesigner(@TempDir Path tempDir) throws IOException {
    // given: файл описания испорчен в невалидный XML
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var descriptionFile = srcDir.resolve("erf").resolve(OLD_NAME + ".xml");
    var report = (ExternalReport) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var formsBefore = report.getForms();
    Files.writeString(descriptionFile, "<MetaDataObject><ExternalReport><Name>unclosed");

    // Контракт ридера: на битом файле исключение не бросается — возвращается
    // разделяемый ExternalReport.EMPTY; это признак неудачи, а не данные для копирования
    assertThat(MDOReader.readExternalSource(descriptionFile, MDCReadSettings.SKIP_SUPPORT))
      .isSameAs(ExternalReport.EMPTY);

    // when
    var updateReport = report.update();

    // then: ошибка в отчёте, контейнер нетронут
    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(updateReport.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(descriptionFile.toAbsolutePath().normalize());
      assertThat(error.mdoReference()).isEqualTo(reportRef(OLD_NAME));
      assertThat(error.message()).contains("Не удалось перечитать внешний источник");
    });
    assertThat(report.getName()).isEqualTo(OLD_NAME);
    assertThat(report.getForms()).isSameAs(formsBefore); // мутаций нет вовсе
  }

  @Test
  void updateWithBrokenDescriptionKeepsContainerUntouchedEdt(@TempDir Path tempDir) throws IOException {
    // given: файл описания EDT испорчен
    var srcDir = copyFixture(EDT_EXTERNAL_SRC, tempDir);
    var descriptionFile = srcDir.resolve("ExternalReports")
      .resolve(OLD_NAME).resolve(OLD_NAME + ".mdo");
    var report = (ExternalReport) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var formsBefore = report.getForms();
    Files.writeString(descriptionFile, "<mdclass:ExternalReport><name>unclosed");

    // Контракт ридера: EDT-ридер на битом файле тоже возвращает ExternalReport.EMPTY
    assertThat(MDOReader.readExternalSource(descriptionFile, MDCReadSettings.SKIP_SUPPORT))
      .isSameAs(ExternalReport.EMPTY);

    // when
    var updateReport = report.update();

    // then
    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(report.getName()).isEqualTo(OLD_NAME);
    assertThat(report.getForms()).isSameAs(formsBefore);
  }

  // ==================== (d) без изменений ====================

  @Test
  void updateWithoutChangesReturnsEmptyReport(@TempDir Path tempDir) throws IOException {
    // given: с момента чтения ничего не менялось
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var descriptionFile = srcDir.resolve("erf").resolve(OLD_NAME + ".xml");
    var report = (ExternalReport) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var formsBefore = report.getForms();

    // when
    var updateReport = report.update();

    // then: пустой отчёт, модель не мутируется
    assertThat(updateReport.isEmpty()).isTrue();
    assertThat(report.getForms()).isSameAs(formsBefore);

    // и: после мутации маркеры обновлены — повторный прогон пуст
    Files.writeString(descriptionFile, Files.readString(descriptionFile)
      .replace("<Name>" + OLD_NAME + "</Name>", "<Name>" + NEW_NAME + "</Name>"));
    var firstUpdate = report.update();
    assertThat(firstUpdate.getChanges()).hasSize(1);
    var secondUpdate = report.update();
    assertThat(secondUpdate.isEmpty()).isTrue();
  }

  // ==================== защитные случаи ====================

  @Test
  void updateOnEmptySingletonReturnsErrorReportWithoutMutations() {
    // given: EMPTY — пустышка, метаданные чтения не фиксировались
    // when
    var updateReport = ExternalReport.EMPTY.update();

    // then: отчёт с ошибкой, без мутаций
    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(ExternalReport.EMPTY.getName()).isEqualTo("empty");
    assertThat(ExternalReport.EMPTY.getSourceState()).isNull();
  }

  @Test
  void updateWithoutSourceStateReturnsErrorReportWithoutMutations() {
    // given: контейнер собран через builder — не читался с диска
    var built = ExternalReport.builder().name("Собранный").build();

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
    var root = srcDir.resolve("erf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var report = (ExternalReport) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);

    // when: явный путь в дереве источника
    var moduleFile = root.resolve(OLD_NAME).resolve("Ext").resolve("ObjectModule.bsl");
    var updateReport = report.update(List.of(moduleFile));

    // then: перечитывание состоялось
    assertThat(updateReport.hasErrors()).isFalse();
    assertThat(updateReport.getChanges()).containsExactly(
      new UpdateReport.Change(reportRef(OLD_NAME), UpdateReport.Kind.RELOADED));
  }

  @Test
  void updateWithTrustedPathOutsideRootReturnsError(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("erf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var report = (ExternalReport) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);

    // when: путь вне корня контейнера (соседний источник в том же src)
    var outsideFile = srcDir.resolve("epf").resolve("ТестоваяВнешняяОбработка.xml");
    var updateReport = report.update(List.of(outsideFile));

    // then: ошибка, без перечитывания и мутаций
    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(updateReport.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("Путь вне корня"));
    assertThat(report.getName()).isEqualTo(OLD_NAME);
  }

  @Test
  void updateWithDeletedDescriptorReportsErrorInsteadOfNeighbour(@TempDir Path tempDir) throws IOException {
    // given: два описания одного типа в одном каталоге; источник создан
    // по первому файлу описания
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var descriptionFile = srcDir.resolve("erf").resolve(OLD_NAME + ".xml");
    var neighbourFile = srcDir.resolve("erf").resolve("ВторойОтчет.xml");
    Files.writeString(neighbourFile, Files.readString(descriptionFile)
      .replace("<Name>" + OLD_NAME + "</Name>", "<Name>ВторойОтчет</Name>"));
    var report = (ExternalReport) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var identity = report;

    // when: исходное описание удалено, валидный сосед того же типа остался
    Files.delete(descriptionFile);
    var updateReport = report.update();

    // then: ошибка об отсутствии ИСХОДНОГО описания; контейнер нетронут —
    // данные соседа не перепривязываются к экземпляру (выбор соседа недопустим)
    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(descriptionFile);
      assertThat(error.message()).contains("отсутствует");
    });
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(report).isSameAs(identity);
    assertThat(report.getName()).isEqualTo(OLD_NAME);
  }

  // ==================== helpers ====================

  private static MdoReference reportRef(String name) {
    return MdoReference.create(MDOType.EXTERNAL_REPORT, name);
  }

  private static ObjectForm findForm(ExternalReport report, String name) {
    return report.getForms().stream()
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
