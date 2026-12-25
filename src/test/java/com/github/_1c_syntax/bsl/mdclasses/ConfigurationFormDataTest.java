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
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Перечитывание sidecar данных формы конфигурации ({@code Ext/Form.xml} для
 * Конфигуратора, {@code Form.form} для EDT) при {@code Configuration.update()}.
 * Строгой проверки файлов данных формы нет: существующий, но нечитаемый sidecar
 * трактуется как пустая форма — перечитывание проходит без ошибки, данные формы
 * становятся пустыми. Легитимно отсутствующий sidecar трактуется так же — пустая
 * форма без ошибки. После восстановления файла следующее обновление перечитывает
 * валидные данные формы. Сценарии симметричны для обоих форматов исходников.
 * <p>
 * Кейсы: (1) битый sidecar — пустые данные формы без ошибки; (2) восстановление
 * файла — следующее обновление возвращает валидные данные формы; (3)
 * отсутствующий sidecar — пустые данные формы без ошибки; (4) исчезновение
 * sidecar обработано однократно — маркер исчезнувшего файла удалён, следующее
 * обновление молчит (без циклического RELOADED владельца).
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
  private static final String FORM_NAME = "ФормаЭлемента";

  // (1) Designer: существующий, но нечитаемый sidecar -> перечитывание успешно,
  // данные формы пустые (строгой проверки нет: битая форма трактуется как пустая)
  @Test
  void updateWithBrokenFormSidecarResultsInEmptyDataDesigner(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии фикстура; у объекта валидный sidecar данных формы
    var root = copyFixture(DESIGNER_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var formDataFile = designerFormDataFile(root);
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isFalse();

    // when: файл данных формы испорчен в невалидный XML (дочерний объект, не описание)
    Files.writeString(formDataFile, "<Form><Attribute name=\"Реквизит1\" id=\"2\">");

    // then: ошибки нет — перечитывание прошло, данные формы пустые
    var report = configuration.update();

    assertThat(report.hasErrors()).isFalse();
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isTrue();
  }

  // (2) Designer: восстановление файла -> следующее обновление перечитывает
  // валидные данные формы
  @Test
  void updateAfterFormSidecarRestoredSucceedsDesigner(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии фикстура; файл данных формы испорчен
    var root = copyFixture(DESIGNER_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var formDataFile = designerFormDataFile(root);
    var formDataBefore = Files.readString(formDataFile);
    Files.writeString(formDataFile, "<Form><Attribute name=\"Реквизит1\" id=\"2\">");
    // строгости нет: битая форма при первом обновлении трактуется как пустая, без ошибки
    assertThat(configuration.update().hasErrors()).isFalse();

    // when: файл восстановлен в исходное состояние
    Files.writeString(formDataFile, formDataBefore);

    // then: следующее обновление перечитывает валидные данные формы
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

  // (4) EDT: существующий, но нечитаемый sidecar -> перечитывание успешно,
  // данные формы пустые (строгой проверки нет: битая форма трактуется как пустая)
  @Test
  void updateWithBrokenFormSidecarResultsInEmptyDataEdt(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии EDT-фикстура; у объекта валидный sidecar данных формы
    var root = copyFixture(EDT_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var formDataFile = edtFormDataFile(root);
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isFalse();

    // when: файл данных формы испорчен в невалидный XML (дочерний объект, не описание)
    Files.writeString(formDataFile, "<form:Form><items><name>unclosed");

    // then: ошибки нет — перечитывание прошло, данные формы пустые
    var report = configuration.update();

    assertThat(report.hasErrors()).isFalse();
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isTrue();
  }

  // (5) EDT: восстановление файла -> следующее обновление перечитывает
  // валидные данные формы
  @Test
  void updateAfterFormSidecarRestoredSucceedsEdt(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии EDT-фикстура; файл данных формы испорчен
    var root = copyFixture(EDT_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var formDataFile = edtFormDataFile(root);
    var formDataBefore = Files.readString(formDataFile);
    Files.writeString(formDataFile, "<form:Form><items><name>unclosed");
    // строгости нет: битая форма при первом обновлении трактуется как пустая, без ошибки
    assertThat(configuration.update().hasErrors()).isFalse();

    // when: файл восстановлен в исходное состояние
    Files.writeString(formDataFile, formDataBefore);

    // then: следующее обновление перечитывает валидные данные формы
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

  // (7) Designer: исчезновение sidecar обработано однократно — маркер исчезнувшего
  // файла удалён (владелец успешно перечитан), следующее обновление молчит:
  // без циклического RELOADED владельца
  @Test
  void updateWithAbsentFormSidecarRemovesMarkerAndRepeatIsSilentDesigner(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyFixture(DESIGNER_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var formDataFile = designerFormDataFile(root);
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isFalse();

    // when: файл данных формы исчез из дерева исходников
    Files.delete(formDataFile);

    // then: перечитывание успешно, данные формы пустые (не ошибка)
    var report = configuration.update();
    assertThat(report.hasErrors()).isFalse();
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isTrue();

    // и: маркер исчезнувшего файла удалён — исчезновение обработано успешно
    // перечитанным владельцем, подвешенный маркер не требуется
    assertThat(configuration.getSourceState().getMarkers()).doesNotContainKey(formDataFile);

    // и: следующее обновление молчит — исчезнувший файл не помечен изменённым,
    // владелец не репортится RELOADED циклически
    var secondReport = configuration.update();
    assertThat(secondReport.hasErrors()).isFalse();
    assertThat(secondReport.getChanges()).isEmpty();
  }

  // (8) EDT: исчезновение sidecar обработано однократно — маркер исчезнувшего
  // файла удалён (владелец успешно перечитан), следующее обновление молчит
  @Test
  void updateWithAbsentFormSidecarRemovesMarkerAndRepeatIsSilentEdt(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyFixture(EDT_CF_FIXTURE, tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var formDataFile = edtFormDataFile(root);
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isFalse();

    // when: файл данных формы исчез из дерева исходников
    Files.delete(formDataFile);

    // then: перечитывание успешно, данные формы пустые (не ошибка)
    var report = configuration.update();
    assertThat(report.hasErrors()).isFalse();
    assertThat(findForm(findCatalog(configuration), FORM_NAME).getData().isEmpty()).isTrue();

    // и: маркер исчезнувшего файла удалён, следующее обновление молчит
    assertThat(configuration.getSourceState().getMarkers()).doesNotContainKey(formDataFile);
    var secondReport = configuration.update();
    assertThat(secondReport.hasErrors()).isFalse();
    assertThat(secondReport.getChanges()).isEmpty();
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