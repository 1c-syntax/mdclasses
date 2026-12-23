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
import com.github._1c_syntax.bsl.mdo.children.ObjectForm;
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
 * Перечитывание sidecar данных формы конфигурации ({@code Ext/Form.xml} для
 * Конфигуратора, {@code Form.form} для EDT) при {@code Configuration.update()}:
 * существующий, но нечитаемый файл данных формы не должен молча подменять
 * валидные данные живого контейнера пустой формой — перечитывание репортит
 * ошибку, старый объект сохраняется, маркер файла подвешен. Легитимно
 * отсутствующий sidecar продолжает трактоваться как пустая форма без ошибки.
 * Сценарии симметричны для обоих форматов исходников.
 * <p>
 * Кейсы: (1) битый sidecar — ошибка перечитывания, объект и маркер сохранены;
 * (2) восстановление файла — перечитывание успешно, маркер опубликован;
 * (3) отсутствующий sidecar — пустые данные формы без ошибки.
 * <p>
 * Мутации ФС — только на копиях фикстур (designer cf / EDT configuration)
 * в {@code @TempDir}.
 */
class ConfigurationFormDataTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");
  private static final Path EDT_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "mdclasses", "configuration");

  private static final String CATALOG_NAME = "Справочник1";
  private static final String CATALOG_FULL_NAME = "Catalog." + CATALOG_NAME;
  private static final String FORM_NAME = "ФормаЭлемента";

  // (1) Designer: существующий, но нечитаемый sidecar -> ошибка перечитывания,
  // старый объект с валидными данными сохранён, маркер подвешен
  @Test
  void updateWithBrokenFormSidecarReportsReloadErrorDesigner(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии фикстура; у объекта валидный sidecar данных формы
    var root = copyFixture(DESIGNER_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var formDataFile = designerFormDataFile(root);
    assertThat(findForm(oldCatalog, FORM_NAME).getData().isEmpty()).isFalse();

    // when: файл данных формы испорчен в невалидный XML (дочерний объект, не описание)
    Files.writeString(formDataFile, "<Form><Attribute name=\"Реквизит1\" id=\"2\">");

    // then: перечитывание отклонено — ошибка в отчёте, изменений нет
    var report = configuration.update();

    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.mdoReference()).isEqualTo(MdoReference.create(MDOType.CATALOG, CATALOG_NAME));
      assertThat(error.message()).contains("Не удалось перечитать объект", CATALOG_FULL_NAME);
    });
    // и: старый объект с валидными данными формы сохранён, маркер подвешен
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
    assertThat(findForm(oldCatalog, FORM_NAME).getData().isEmpty()).isFalse();
    assertThat(configuration.sourceState.isCurrent(formDataFile)).isFalse();
    assertThat(configuration.sourceState.markerOf(formDataFile)).isNotNull();
  }

  // (2) Designer: восстановление файла -> перечитывание успешен, маркер опубликован
  @Test
  void updateAfterFormSidecarRestoredSucceedsDesigner(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии фикстура; файл данных формы испорчен
    var root = copyFixture(DESIGNER_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var formDataFile = designerFormDataFile(root);
    var formDataBefore = Files.readString(formDataFile);
    Files.writeString(formDataFile, "<Form><Attribute name=\"Реквизит1\" id=\"2\">");
    assertThat(configuration.update().hasErrors()).isTrue();

    // when: файл восстановлен в исходное состояние
    Files.writeString(formDataFile, formDataBefore);

    // then: перечитывание успешно, данные формы валидны, маркер опубликован
    var report = configuration.update();

    assertThat(report.hasErrors()).isFalse();
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isFalse();
    assertThat(configuration.sourceState.isCurrent(formDataFile)).isTrue();
  }

  // (3) Designer: легитимно отсутствующий sidecar -> пустая форма без ошибки
  @Test
  void updateWithAbsentFormSidecarSucceedsWithEmptyDataDesigner(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyFixture(DESIGNER_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var formDataFile = designerFormDataFile(root);
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isFalse();

    // when: файл данных формы исчез из дерева исходников (детект по маркерам)
    Files.delete(formDataFile);

    // then: перечитывание успешно, данные формы пустые (не ошибка)
    var report = configuration.update();

    assertThat(report.hasErrors()).isFalse();
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isTrue();
  }

  // (4) EDT: существующий, но нечитаемый sidecar -> ошибка перечитывания,
  // старый объект с валидными данными сохранён, маркер подвешен
  @Test
  void updateWithBrokenFormSidecarReportsReloadErrorEdt(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии EDT-фикстура; у объекта валидный sidecar данных формы
    var root = copyFixture(EDT_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var formDataFile = edtFormDataFile(root);
    assertThat(findForm(oldCatalog, FORM_NAME).getData().isEmpty()).isFalse();

    // when: файл данных формы испорчен в невалидный XML (дочерний объект, не описание)
    Files.writeString(formDataFile, "<form:Form><items><name>unclosed");

    // then: перечитывание отклонено — ошибка в отчёте, изменений нет
    var report = configuration.update();

    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.mdoReference()).isEqualTo(MdoReference.create(MDOType.CATALOG, CATALOG_NAME));
      assertThat(error.message()).contains("Не удалось перечитать объект", CATALOG_FULL_NAME);
    });
    // и: старый объект с валидными данными формы сохранён, маркер подвешен
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
    assertThat(findForm(oldCatalog, FORM_NAME).getData().isEmpty()).isFalse();
    assertThat(configuration.sourceState.isCurrent(formDataFile)).isFalse();
    assertThat(configuration.sourceState.markerOf(formDataFile)).isNotNull();
  }

  // (5) EDT: восстановление файла -> перечитывание успешно, маркер опубликован
  @Test
  void updateAfterFormSidecarRestoredSucceedsEdt(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии EDT-фикстура; файл данных формы испорчен
    var root = copyFixture(EDT_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var formDataFile = edtFormDataFile(root);
    var formDataBefore = Files.readString(formDataFile);
    Files.writeString(formDataFile, "<form:Form><items><name>unclosed");
    assertThat(configuration.update().hasErrors()).isTrue();

    // when: файл восстановлен в исходное состояние
    Files.writeString(formDataFile, formDataBefore);

    // then: перечитывание успешно, данные формы валидны, маркер опубликован
    var report = configuration.update();

    assertThat(report.hasErrors()).isFalse();
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isFalse();
    assertThat(configuration.sourceState.isCurrent(formDataFile)).isTrue();
  }

  // (6) EDT: легитимно отсутствующий sidecar -> пустая форма без ошибки
  @Test
  void updateWithAbsentFormSidecarSucceedsWithEmptyDataEdt(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyFixture(EDT_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var formDataFile = edtFormDataFile(root);
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isFalse();

    // when: файл данных формы исчез из дерева исходников (детект по маркерам)
    Files.delete(formDataFile);

    // then: перечитывание успешно, данные формы пустые (не ошибка)
    var report = configuration.update();

    assertThat(report.hasErrors()).isFalse();
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isTrue();
  }

  // ==================== helpers ====================

  private static Path designerFormDataFile(Path root) {
    return root.resolve("Catalogs").resolve(CATALOG_NAME)
      .resolve("Forms").resolve(FORM_NAME).resolve("Ext").resolve("Form.xml");
  }

  private static Path edtFormDataFile(Path root) {
    return root.resolve("src").resolve("Catalogs").resolve(CATALOG_NAME)
      .resolve("Forms").resolve(FORM_NAME).resolve("Form.form");
  }

  private static Path copyFixture(Path fixture, Path tempDir) throws IOException {
    var root = tempDir.resolve("cf");
    PathUtils.copyDirectory(fixture, root);
    return root;
  }

  private static Catalog findCatalog(Configuration configuration) {
    return configuration.getCatalogs().stream()
      .filter(catalog -> CATALOG_NAME.equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }

  private static ObjectForm findForm(Catalog catalog, String name) {
    return catalog.getForms().stream()
      .filter(form -> name.equals(form.getName()))
      .findFirst()
      .orElseThrow();
  }
}