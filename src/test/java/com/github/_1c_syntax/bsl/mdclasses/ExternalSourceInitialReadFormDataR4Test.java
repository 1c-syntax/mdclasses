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
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Замечание R4 #5035401351: строгая проверка файла данных формы применяется
 * только к перечитыванию (путь обновления). При ПЕРВОНОЧАЛЬНОМ чтении внешнего
 * источника ({@code MDClasses.createExternalSource}) битый Form.xml/Form.form
 * не должен превращать внешний источник в EMPTY-сентинел: объект обязан
 * вернуться с пустыми данными формы, как и прежде (исходное прощение).
 * Строгость перечитывания проверяется тестами R2
 * {@link ExternalDataProcessorFormDataReviewR2R3Test} — они остаются зелёными.
 * <p>
 * Мутации ФС — только на копиях фикстур (designer epf / EDT external) в {@code @TempDir}.
 */
class ExternalSourceInitialReadFormDataR4Test {

  private static final Path DESIGNER_EXTERNAL_SRC =
    Path.of("src", "test", "resources", "ext", "designer", "external", "src");
  private static final Path EDT_EXTERNAL_SRC =
    Path.of("src", "test", "resources", "ext", "edt", "external", "src");

  private static final String OLD_NAME = "ТестоваяВнешняяОбработка";
  private static final String FORM_NAME = "Форма";

  // (1) Designer: первое чтение с битым Form.xml — объект возвращён, данные формы пустые
  @Test
  void initialReadWithBrokenFormDataReturnsObjectDesigner(@TempDir Path tempDir) throws IOException {
    // given: копия designer-фикстура внешнего обработчика;
    // файл данных формы испорчен в невалидный XML (дочерний объект, не описание)
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("epf");
    var descriptionFile = root.resolve(OLD_NAME + ".xml");
    var formDataFile = root.resolve(OLD_NAME)
      .resolve("Forms").resolve(FORM_NAME).resolve("Ext").resolve("Form.xml");
    Files.writeString(formDataFile, "<Form><Attribute name=\"Реквизит1\" id=\"2\">");

    // when: первичное чтение внешнего источника
    var result = MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);

    // then: объект возвращён (не EMPTY-сентинел), данные формы пустые, без исключения
    assertThat(result).isInstanceOf(ExternalDataProcessor.class);
    var processor = (ExternalDataProcessor) result;
    assertThat(processor.getName()).isEqualTo(OLD_NAME);
    assertThat(findForm(processor, FORM_NAME).getData().isEmpty()).isTrue();
  }

  // (2) EDT: первое чтение с битым Form.form — объект возвращён, данные формы пустые
  @Test
  void initialReadWithBrokenFormDataReturnsObjectEdt(@TempDir Path tempDir) throws IOException {
    // given: копия EDT-фикстура внешнего обработчика;
    // файл данных формы испорчен в невалидный XML (дочерний объект, не описание)
    var srcDir = copyFixture(EDT_EXTERNAL_SRC, tempDir);
    var root = srcDir.resolve("ExternalDataProcessors").resolve(OLD_NAME);
    var descriptionFile = root.resolve(OLD_NAME + ".mdo");
    var formDataFile = root.resolve("Forms").resolve(FORM_NAME).resolve("Form.form");
    Files.writeString(formDataFile, "<form:Form><items><name>unclosed");

    // when: первичное чтение внешнего источника
    var result = MDClasses.createExternalSource(descriptionFile, MDCReadSettings.TRACK_CHANGES);

    // then: объект возвращён (не EMPTY-сентинел), данные формы пустые, без исключения
    assertThat(result).isInstanceOf(ExternalDataProcessor.class);
    var processor = (ExternalDataProcessor) result;
    assertThat(processor.getName()).isEqualTo(OLD_NAME);
    assertThat(findForm(processor, FORM_NAME).getData().isEmpty()).isTrue();
  }

  // ==================== helpers ====================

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