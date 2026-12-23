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

import com.github._1c_syntax.bsl.mdo.Interface;
import com.github._1c_syntax.bsl.mdo.Style;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Базовое состояние ({@link SourceState}) не фиксируется, если источник явного
 * EDT-дескриптора расходится с источником корня: корень определяется по каталогу
 * (Конфигуратор приоритетнее EDT), а дескриптор — по своему имени (Configuration.mdo —
 * EDT). Без отклонения {@code update()} проходит проверку формата по зафиксированному
 * состоянию и применяет состав чужого формата к EDT-модели. Мутации файловой
 * системы — только на копиях фикстур в {@code @TempDir}.
 */
class MDClassesEdtBaselineReviewR2R3Test {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");

  private static final Path EDT_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "mdclasses", "configuration");

  /**
   * Записи ChildObjects файла состава Конфигуратора, удаляемые из копии фикстуры:
   * состав Конфигуратора становится отличным от EDT-состава (без этих трёх объектов),
   * чтобы применение чужого состава было заметно по модели
   */
  private static final Set<String> REMOVED_CHILD_OBJECTS = Set.of(
    "<Style>Стиль</Style>",
    "<Interface>Интерфейс1</Interface>",
    "<Interface>Интерфейс2</Interface>"
  );

  @Test
  void edtDescriptorInDesignerRootRejectsBaseline(@TempDir Path tempDir) throws IOException {
    // given: смешанное дерево — состав Конфигуратора (Configuration.xml и каталоги
    // групп) и дерево EDT (src/, unknown/, DT-INF/) в одном корне; из файла состава
    // Конфигуратора удалены три объекта, чтобы составы различались
    var root = copyMixedTree(tempDir);
    var edtDescriptor = root.resolve("src").resolve("Configuration").resolve("Configuration.mdo");

    // when: явный EDT-дескриптор в корне, где формат определяется как Конфигуратор
    var result = MDClasses.createConfiguration(edtDescriptor, MDCReadSettings.TRACK_CHANGES);

    // then: базовое состояние не фиксируется — источник дескриптора (EDT)
    // расходится с источником корня (DESIGNER)
    assertThat(result).isInstanceOf(Configuration.class);
    var configuration = (Configuration) result;
    var childrenBefore = configuration.getChildren().size();
    assertThat(configuration.sourceState)
      .as("базовое состояние не фиксируется при расхождении источника дескриптора и корня")
      .isNull();

    // и: update() возвращает ошибку до дельты; EDT-модель нетронута
    Files.setLastModifiedTime(root.resolve("Configuration.xml"),
      FileTime.from(Instant.now().plusSeconds(60)));
    var report = configuration.update();
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors().get(0).message()).contains("не читался с диска");
    assertThat(configuration.getChildren()).hasSize(childrenBefore);
    assertThat(configuration.getInterfaces())
      .extracting(Interface::getName)
      .containsExactlyInAnyOrder("Интерфейс1", "Интерфейс2");
    assertThat(configuration.getStyles())
      .extracting(Style::getName)
      .containsExactly("Стиль");
  }

  @Test
  void pureEdtProjectKeepsBaselineAndReloadsChangedObject(@TempDir Path tempDir) throws IOException {
    // given: чистый EDT-проект — в корне нет файлов формата Конфигуратора
    var root = copyEdtFixture(tempDir);
    var edtDescriptor = root.resolve("src").resolve("Configuration").resolve("Configuration.mdo");

    // when
    var result = MDClasses.createConfiguration(edtDescriptor, MDCReadSettings.TRACK_CHANGES);

    // then: источник дескриптора (EDT) совпадает с источником корня — состояние фиксируется
    assertThat(result).isInstanceOf(Configuration.class);
    var configuration = (Configuration) result;
    var state = configuration.sourceState;
    assertThat(state).isNotNull();
    assertThat(state.getRoot()).isEqualTo(root.toAbsolutePath().normalize());

    // и: изменение файла объекта детектится и перечитывается
    var catalogFile = root.resolve("src").resolve("Catalogs")
      .resolve("Справочник1").resolve("Справочник1.mdo");
    Files.setLastModifiedTime(catalogFile, FileTime.from(Instant.now().plusSeconds(60)));
    var report = configuration.update();
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges())
      .containsExactly(new UpdateReport.Change(
        MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));
  }

  /**
   * Смешанное дерево: полная копия фикстуры Конфигуратора и дерево EDT в одном
   * каталоге (коллизий нет: Конфигуратор — Configuration.xml и каталоги групп
   * во множественном числе, EDT — src/, unknown/, DT-INF/), затем из скопированного
   * файла состава Конфигуратора удаляются три записи ChildObjects
   */
  private static Path copyMixedTree(Path tempDir) throws IOException {
    var root = tempDir.resolve("mixed");
    PathUtils.copyDirectory(DESIGNER_CF_FIXTURE, root);
    PathUtils.copyDirectory(EDT_CF_FIXTURE, root);

    // файл состава Конфигуратора: UTF-8 с BOM, терминаторы строк CRLF —
    // чтение и запись в том же кодировании, разделители строк сохраняются
    var configurationXml = root.resolve("Configuration.xml");
    var content = Files.readString(configurationXml, StandardCharsets.UTF_8);
    var filtered = Arrays.stream(content.split("\r\n", -1))
      .filter(line -> !REMOVED_CHILD_OBJECTS.contains(line.trim()))
      .collect(Collectors.joining("\r\n"));
    Files.writeString(configurationXml, filtered, StandardCharsets.UTF_8);
    return root;
  }

  private static Path copyEdtFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("cfg");
    PathUtils.copyDirectory(EDT_CF_FIXTURE, root);
    return root;
  }
}
