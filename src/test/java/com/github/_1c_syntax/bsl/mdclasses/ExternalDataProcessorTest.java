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

import com.github._1c_syntax.bsl.mdo.Module;
import com.github._1c_syntax.bsl.mdo.children.ObjectForm;
import com.github._1c_syntax.bsl.support.SupportVariant;
import com.github._1c_syntax.bsl.test_utils.Fixtures;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.aggregator.ArgumentsAccessor;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Чтение внешнего обработчика: структура модели из фикстур (Конфигуратор и EDT)
 * и чтение источника с битым файлом данных формы — источник не должен
 * превращаться в EMPTY-сентинел: объект возвращается с пустыми данными формы.
 * Строгой проверки данных формы нет: перечитывание ведёт себя как первичное
 * чтение (см. {@link ExternalDataProcessorUpdateTest}).
 * <p>
 * Мутации ФС — только на копиях фикстур (designer epf / EDT external)
 * в {@code @TempDir}.
 */
class ExternalDataProcessorTest {

  private static final Path DESIGNER_EXTERNAL_SRC =
    Path.of("src", "test", "resources", "ext", "designer", "external", "src");
  private static final Path EDT_EXTERNAL_SRC =
    Path.of("src", "test", "resources", "ext", "edt", "external", "src");

  private static final String OLD_NAME = "ТестоваяВнешняяОбработка";
  private static final String FORM_NAME = "Форма";

  @ParameterizedTest
  @CsvSource(
    {
      "true, external, ТестоваяВнешняяОбработка",
      "false, external, ТестоваяВнешняяОбработка"
    }
  )
  void test(ArgumentsAccessor argumentsAccessor) {
    var mdc = Fixtures.get(argumentsAccessor);
    assertThat(mdc).isInstanceOf(ExternalDataProcessor.class);

    var epf = (ExternalDataProcessor) mdc;
    assertThat(epf).isNotNull();

    assertThat(epf.getModules())
      .hasSize(1)
      .allMatch(module -> module.getSupportVariant().equals(SupportVariant.NONE));
    assertThat(epf.getModules().stream().filter(Module::isProtected)).isEmpty();

    assertThat(epf.getAllModules())
      .hasSize(2)
      .allMatch(module -> module.getSupportVariant().equals(SupportVariant.NONE));
    assertThat(epf.getAllModules().stream().filter(Module::isProtected)).isEmpty();

    assertThat(epf.getChildren())
      .hasSize(5)
      .allMatch(md -> md.getSupportVariant().equals(SupportVariant.NONE));

    assertThat(epf.getPlainChildren())
      .hasSize(7)
      .allMatch(md -> md.getSupportVariant().equals(SupportVariant.NONE));

    assertThat(epf.getForms()).hasSize(2);
    assertThat(epf.getForms().stream().filter(form -> !form.getData().isEmpty())).hasSize(1);
    assertThat(epf.getForms().stream().filter(form -> form.getData().isEmpty())).hasSize(1);
  }

  // ==================== первичное чтение с битыми данными формы ====================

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
