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

import com.github._1c_syntax.bsl.reader.MDOReader;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Чтение битых файлов исходников не должно удерживать дескрипторы файлов:
 * на Windows открытые файлы блокируют удаление, и очистка {@code @TempDir}
 * после теста завершается ошибкой. Проверка дескрипторов доступна через
 * {@code /proc} (Linux); на других ОС охраной служит очистка {@code @TempDir}.
 */
@EnabledOnOs(OS.LINUX)
class BrokenSourceFileHandleTest {

  private static final Path EDT_CONFIGURATION_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "mdclasses", "configuration");
  private static final Path EDT_EXTERNAL_SRC_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "external", "src");
  private static final Path DESIGNER_EXTERNAL_SRC_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "external", "src");

  @Test
  void brokenEdtCompositionReadReleasesFileHandle(@TempDir Path tempDir) throws IOException {
    // given: битый файл состава EDT: разбор прерывается на инициализации парсера
    var root = tempDir.resolve("cfg");
    PathUtils.copyDirectory(EDT_CONFIGURATION_FIXTURE, root);
    var configurationFile = root.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
    Files.writeString(configurationFile, "<mdclass:Configuration><commonModules>Module.ТестовыйМодуль");

    // when: чтение состава прерывается исключением
    var reader = CompositionReader.of(root);
    assertThatThrownBy(reader::readComposition).isInstanceOf(RuntimeException.class);

    // then: дескриптор файла освобождён
    assertThat(openHandlesUnder(root)).isEmpty();
  }

  @Test
  void brokenEdtDescriptionReadReleasesFileHandle(@TempDir Path tempDir) throws IOException {
    // given: битый файл описания EDT
    var srcDir = tempDir.resolve("external-src");
    PathUtils.copyDirectory(EDT_EXTERNAL_SRC_FIXTURE, srcDir);
    var descriptionFile = srcDir.resolve("ExternalReports")
      .resolve("ТестовыйВнешнийОтчет").resolve("ТестовыйВнешнийОтчет.mdo");
    Files.writeString(descriptionFile, "<mdclass:ExternalReport><name>unclosed");

    // when: ридер на битом файле возвращает EMPTY
    assertThat(MDOReader.readExternalSource(descriptionFile, MDCReadSettings.SKIP_SUPPORT))
      .isSameAs(ExternalReport.EMPTY);

    // then: дескриптор файла освобождён
    assertThat(openHandlesUnder(srcDir)).isEmpty();
  }

  @Test
  void brokenNeighborConfigurationReadReleasesFileHandle(@TempDir Path tempDir) throws IOException {
    // given: валидный внешний отчёт Конфигуратора и битый Configuration.xml
    // соседнего формата в том же корне: обход дерева при фиксации состояния
    // наталкивается на исключение парсера состава
    var srcDir = tempDir.resolve("external-src");
    PathUtils.copyDirectory(DESIGNER_EXTERNAL_SRC_FIXTURE, srcDir);
    var erfDir = srcDir.resolve("erf");
    Files.writeString(erfDir.resolve("Configuration.xml"), "не xml вовсе <<<");
    var reportFile = erfDir.resolve("ТестовыйВнешнийОтчет.xml");

    // when
    MDClasses.createExternalSource(reportFile, MDCReadSettings.TRACK_CHANGES);

    // then: дескрипторы файлов освобождены
    assertThat(openHandlesUnder(srcDir)).isEmpty();
  }

  private static List<String> openHandlesUnder(Path dir) throws IOException {
    var handles = new ArrayList<String>();
    try (var stream = Files.list(Path.of("/proc/self/fd"))) {
      for (var fd : stream.toList()) {
        try {
          var target = Files.readSymbolicLink(fd);
          if (target.startsWith(dir)) {
            handles.add(target.toString());
          }
        } catch (IOException ignored) {
          // дескриптор мог закрыться между чтением каталога и снятием ссылки
        }
      }
    }
    return handles;
  }
}
