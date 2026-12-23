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
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Замечание R2 #5030349003: битый файл данных формы ({@code Ext/Form.xml} для
 * Designer, {@code Form.form} для EDT) при обновлении внешнего обработчика не
 * должен молча подменять валидные данные пустыми и двигать маркеры. Обновление
 * обязано отклонить неудачное перечитывание: сообщить ошибку и сохранить прежние
 * данные и маркеры. Легитимно отсутствующий файл данных формы продолжает
 * работать как пустая форма. Сценарии симметричны для обоих форматов исходников.
 * <p>
 * Мутации ФС — только на копиях фикстур (designer epf / EDT external) в {@code @TempDir}.
 */
class ExternalDataProcessorFormDataReviewR2R3Test {

  private static final Path DESIGNER_EXTERNAL_SRC =
    Path.of("src", "test", "resources", "ext", "designer", "external", "src");
  private static final Path EDT_EXTERNAL_SRC =
    Path.of("src", "test", "resources", "ext", "edt", "external", "src");

  private static final String OLD_NAME = "ТестоваяВнешняяОбработка";
  private static final String FORM_NAME = "Форма";

  // (1) битый файл данных формы -> ошибка в отчёте, данные и маркеры сохранены
  @Test
  void updateWithBrokenFormDataKeepsContainerUntouchedDesigner(@TempDir Path tempDir) throws IOException {
    // given: внешняя обработка из копии designer-фикстура; данные формы валидны
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("epf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var identity = processor;
    var formsBefore = processor.getForms();
    var stateBefore = processor.getSourceState();
    assertThat(findForm(processor, FORM_NAME).getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("Объект", "Реквизит1");

    // when: файл данных формы испорчен в невалидный XML (дочерний объект, не описание)
    var formDataFile = root.resolve(OLD_NAME)
      .resolve("Forms").resolve(FORM_NAME).resolve("Ext").resolve("Form.xml");
    Files.writeString(formDataFile, "<Form><Attribute name=\"Реквизит1\" id=\"2\">");

    // then: перечитывание отклонено — ошибка в отчёте, контейнер нетронут
    var updateReport = processor.update();

    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(updateReport.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(descriptionFile.toAbsolutePath().normalize());
      assertThat(error.mdoReference()).isEqualTo(processorRef(OLD_NAME));
      assertThat(error.message()).contains("Не удалось перечитать внешний источник");
    });
    // и: идентичность, данные и маркеры сохранены — мутаций нет вовсе
    assertThat(processor).isSameAs(identity);
    assertThat(processor.getForms()).isSameAs(formsBefore);
    assertThat(processor.getSourceState()).isSameAs(stateBefore);
    assertThat(findForm(processor, FORM_NAME).getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("Объект", "Реквизит1");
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

  // (4) EDT: битый файл данных формы -> ошибка в отчёте, данные и маркеры сохранены
  @Test
  void updateWithBrokenFormDataKeepsContainerUntouchedEdt(@TempDir Path tempDir) throws IOException {
    // given: внешняя обработка из копии EDT-фикстура; данные формы валидны
    var srcDir = copyFixture(EDT_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("ExternalDataProcessors").resolve(OLD_NAME);
    var descriptionFile = root.resolve(OLD_NAME + ".mdo");
    var processor = (ExternalDataProcessor) MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);
    var identity = processor;
    var formsBefore = processor.getForms();
    var stateBefore = processor.getSourceState();
    assertThat(findForm(processor, FORM_NAME).getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("Объект", "Реквизит1");

    // when: файл данных формы испорчен в невалидный XML (дочерний объект, не описание)
    var formDataFile = root.resolve("Forms").resolve(FORM_NAME).resolve("Form.form");
    Files.writeString(formDataFile, "<form:Form><items><name>unclosed");

    // then: перечитывание отклонено — ошибка в отчёте, контейнер нетронут
    var updateReport = processor.update();

    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(updateReport.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(descriptionFile.toAbsolutePath().normalize());
      assertThat(error.mdoReference()).isEqualTo(processorRef(OLD_NAME));
      assertThat(error.message()).contains("Не удалось перечитать внешний источник");
    });
    // и: идентичность, данные и маркеры сохранены — мутаций нет вовсе
    assertThat(processor).isSameAs(identity);
    assertThat(processor.getForms()).isSameAs(formsBefore);
    assertThat(processor.getSourceState()).isSameAs(stateBefore);
    assertThat(findForm(processor, FORM_NAME).getData().getAttributes())
      .extracting(FormItem::getName)
      .containsExactly("Объект", "Реквизит1");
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