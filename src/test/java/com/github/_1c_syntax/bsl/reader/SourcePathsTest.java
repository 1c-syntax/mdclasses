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
package com.github._1c_syntax.bsl.reader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Корень дерева исходников вычисляется из абсолютного нормализованного пути:
 * относительный путь и путь с избыточными сегментами не дают ложного корня
 */
class SourcePathsTest {

  @Test
  void sourceRootReturnsAbsolutePathForRelativeDirectory(@TempDir Path tempDir) {
    // given: относительный путь к каталогу
    var relative = Paths.get("some", "dir");

    // when
    var root = SourcePaths.sourceRoot(relative);

    // then: корень — абсолютный нормализованный путь (относительно текущего каталога)
    assertThat(root).isEqualTo(relative.toAbsolutePath().normalize());
  }

  @Test
  void sourceRootNormalizesEdtFileWithRedundantSegments(@TempDir Path tempDir) throws IOException {
    // given: файл конфигурации EDT по пути с избыточным сегментом ".."
    var project = tempDir.resolve("project");
    var configurationDir = project.resolve("src").resolve("Configuration");
    Files.createDirectories(configurationDir);
    Files.writeString(configurationDir.resolve(SourcePaths.EDT_CONFIGURATION_FILE), "");
    var pathWithDotDot = configurationDir.resolve("..")
      .resolve("Configuration")
      .resolve(SourcePaths.EDT_CONFIGURATION_FILE);

    // when
    var root = SourcePaths.sourceRoot(pathWithDotDot);

    // then: корень — каталог проекта (три уровня вверх от файла), а не src
    assertThat(root).isEqualTo(project.toAbsolutePath().normalize());
  }

  @Test
  void sourceRootNormalizesDesignerFileToParent(@TempDir Path tempDir) throws IOException {
    // given: файл конфигурации Конфигуратора
    var rootDir = tempDir.resolve("cf");
    Files.createDirectories(rootDir);
    Files.writeString(rootDir.resolve(SourcePaths.DESIGNER_CONFIGURATION_FILE), "");

    // when
    var root = SourcePaths.sourceRoot(rootDir.resolve(SourcePaths.DESIGNER_CONFIGURATION_FILE));

    // then: корень — родительский каталог файла
    assertThat(root).isEqualTo(rootDir.toAbsolutePath().normalize());
  }
}
