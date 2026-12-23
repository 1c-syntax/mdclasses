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
 * Резервный путь дескриптора Interface/Style в формате EDT: выгрузка EDT
 * хранит дескрипторы этих объектов не в каталоге типа ({@code src/<группа>/...}),
 * а в {@code unknown/<группа>/<Имя>.xml}. Читатель состава должен возвращать
 * фактический путь дескриптора (зеркаля логику {@code EDTReader.read}) и
 * резолвить владелец по резервному файлу; при наличии стандартного файла
 * приоритет остаётся за ним. Мутации файловой системы — только на копиях
 * фикстур в {@code @TempDir}.
 */
class CompositionReaderEdtFallbackReviewR2R3Test {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");

  private static final Path EDT_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "mdclasses", "configuration");

  @Test
  void objectFilePathForEdtInterfaceUsesFallbackWhenStandardMissing(@TempDir Path tempDir) throws IOException {
    // given
    var reader = CompositionReader.of(copyEdtFixture(tempDir));
    var entry = findEntry(reader, "Interface.Интерфейс1");

    // when
    var objectFile = reader.objectFilePath(entry);

    // then: стандартного src/Interfaces нет — резервный путь из unknown
    assertThat(objectFile)
      .isEqualTo(reader.getRoot().resolve("unknown").resolve("Interfaces")
        .resolve("Интерфейс1.xml"));
  }

  @Test
  void objectFilePathForEdtStyleUsesFallbackWhenStandardMissing(@TempDir Path tempDir) throws IOException {
    // given
    var reader = CompositionReader.of(copyEdtFixture(tempDir));
    var entry = findEntry(reader, "Style.Стиль");

    // when
    var objectFile = reader.objectFilePath(entry);

    // then
    assertThat(objectFile)
      .isEqualTo(reader.getRoot().resolve("unknown").resolve("Styles")
        .resolve("Стиль.xml"));
  }

  @Test
  void ownerOfResolvesEdtFallbackDescriptorFile(@TempDir Path tempDir) throws IOException {
    // given
    var reader = CompositionReader.of(copyEdtFixture(tempDir));

    // when / then: резервные дескрипторы Interface и Style резолвятся в владельцев
    assertThat(reader.ownerOf(reader.getRoot().resolve("unknown").resolve("Interfaces")
      .resolve("Интерфейс1.xml")))
      .contains(MdoReference.create(MDOType.INTERFACE, "Интерфейс1"));
    assertThat(reader.ownerOf(reader.getRoot().resolve("unknown").resolve("Interfaces")
      .resolve("Интерфейс2.xml")))
      .contains(MdoReference.create(MDOType.INTERFACE, "Интерфейс2"));
    assertThat(reader.ownerOf(reader.getRoot().resolve("unknown").resolve("Styles")
      .resolve("Стиль.xml")))
      .contains(MdoReference.create(MDOType.STYLE, "Стиль"));
  }

  @Test
  void standardEdtPathHasPriorityOverFallback(@TempDir Path tempDir) throws IOException {
    // given: в копии фикстуры создан стандартный дескриптор объекта
    var root = copyEdtFixture(tempDir);
    var standardFile = root.resolve("src").resolve("Interfaces")
      .resolve("Интерфейс1").resolve("Интерфейс1.mdo");
    Files.createDirectories(standardFile.getParent());
    Files.writeString(standardFile, "<mdclass:Interface xmlns:mdclass=\"http://g5.1c.ru/v8/dt/metadata\"/>");
    var reader = CompositionReader.of(root);
    var entry = findEntry(reader, "Interface.Интерфейс1");

    // when
    var objectFile = reader.objectFilePath(entry);

    // then: существующий стандартный путь приоритетнее резервного
    assertThat(objectFile).isEqualTo(standardFile.toAbsolutePath().normalize());
    assertThat(reader.ownerOf(standardFile))
      .contains(MdoReference.create(MDOType.INTERFACE, "Интерфейс1"));
    // резервный файл больше не является фактическим дескриптором — владельца не резолвится
    assertThat(reader.ownerOf(root.resolve("unknown").resolve("Interfaces")
      .resolve("Интерфейс1.xml")))
      .isEmpty();
  }

  @Test
  void designerObjectFilePathUnaffectedByFallback(@TempDir Path tempDir) throws IOException {
    // given: формат Конфигуратора — резервный путь EDT к нему не относится
    var reader = CompositionReader.of(copyDesignerFixture(tempDir));
    var entry = findEntry(reader, "Interface.Интерфейс1");

    // when
    var objectFile = reader.objectFilePath(entry);

    // then: стандартный путь Конфигуратора (файл есть в фикстуре)
    assertThat(objectFile)
      .isEqualTo(reader.getRoot().resolve("Interfaces").resolve("Интерфейс1.xml"));
  }

  private static CompositionReader.Entry findEntry(CompositionReader reader, String fullName) {
    return reader.readComposition().stream()
      .filter(entry -> fullName.equals(entry.fullName()))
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
