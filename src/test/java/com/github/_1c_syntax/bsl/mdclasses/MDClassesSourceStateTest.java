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

import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Методы чтения {@link MDClasses} фиксируют {@link SourceState} в контейнерах
 * (поле package-private, тест в том же пакете читает его напрямую).
 * Мутации файловой системы — только на копиях фикстур в {@code @TempDir}.
 */
class MDClassesSourceStateTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");
  private static final Path EDT_CONFIGURATION_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "mdclasses", "configuration");
  private static final Path DESIGNER_EXTERNAL_SRC_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "external", "src");
  private static final Path EDT_EXTERNAL_SRC_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "external", "src");
  private static final Path EDT_SOLUTION_FIXTURE =
    Path.of("src", "test", "resources", "solutions", "sol1");

  @Test
  void createConfigurationDesignerCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyFixture(DESIGNER_CF_FIXTURE, tempDir, "cf");

    // when
    var result = MDClasses.createConfiguration(root);

    // then
    assertThat(result).isInstanceOf(Configuration.class);
    var state = ((Configuration) result).sourceState;
    assertThat(state).isNotNull();
    var normalizedRoot = root.toAbsolutePath().normalize();
    assertThat(state.getRoot()).isEqualTo(normalizedRoot);
    assertThat(state.getMarkers().keySet())
      .contains(normalizedRoot.resolve("Configuration.xml"));
  }

  @Test
  void createConfigurationEdtCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyFixture(EDT_CONFIGURATION_FIXTURE, tempDir, "configuration");

    // when
    var result = MDClasses.createConfiguration(root);

    // then
    assertThat(result).isInstanceOf(Configuration.class);
    var state = ((Configuration) result).sourceState;
    assertThat(state).isNotNull();
    var normalizedRoot = root.toAbsolutePath().normalize();
    assertThat(state.getRoot()).isEqualTo(normalizedRoot);
    assertThat(state.getMarkers().keySet())
      .contains(normalizedRoot.resolve("src").resolve("Configuration").resolve("Configuration.mdo"));
  }

  @Test
  void createConfigurationFromFileNormalizesRootToParent(@TempDir Path tempDir) throws IOException {
    // given: путь-файл конфигурации (а не каталог)
    var root = copyFixture(DESIGNER_CF_FIXTURE, tempDir, "cf");
    var configurationFile = root.resolve("Configuration.xml");

    // when
    var result = MDClasses.createConfiguration(configurationFile);

    // then: корень — родитель файла
    assertThat(result).isInstanceOf(Configuration.class);
    var state = ((Configuration) result).sourceState;
    assertThat(state).isNotNull();
    assertThat(state.getRoot()).isEqualTo(root.toAbsolutePath().normalize());
    assertThat(state.getMarkers().keySet())
      .contains(root.toAbsolutePath().normalize().resolve("Configuration.xml"));
  }

  @Test
  void createConfigurationEdtFileNormalizesRootToProject(@TempDir Path tempDir) throws IOException {
    // given: путь к файлу конфигурации EDT (а не к каталогу)
    var root = copyFixture(EDT_CONFIGURATION_FIXTURE, tempDir, "configuration");
    var configurationFile = root.resolve("src").resolve("Configuration").resolve("Configuration.mdo");

    // when
    var result = MDClasses.createConfiguration(configurationFile);

    // then: корень — каталог проекта, тот же корень, который выводит EDTReader
    assertThat(result).isInstanceOf(Configuration.class);
    var state = ((Configuration) result).sourceState;
    assertThat(state).isNotNull();
    var normalizedRoot = root.toAbsolutePath().normalize();
    assertThat(state.getRoot()).isEqualTo(normalizedRoot);
    // маркеры покрывают не только файл конфигурации, но и деревья объектов проекта
    assertThat(state.getMarkers().keySet())
      .contains(
        configurationFile.toAbsolutePath().normalize(),
        normalizedRoot.resolve("src").resolve("HTTPServices").resolve("HTTPСервис1").resolve("HTTPСервис1.mdo"),
        normalizedRoot.resolve("src").resolve("HTTPServices").resolve("HTTPСервис1").resolve("Module.bsl"));
  }

  @Test
  void createExternalSourceDesignerReportCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC_FIXTURE, tempDir, "external-src");
    var reportFile = srcDir.resolve("erf").resolve("ТестовыйВнешнийОтчет.xml");

    // when
    var result = MDClasses.createExternalSource(reportFile);

    // then: корень — каталог файла
    assertThat(result).isInstanceOf(ExternalReport.class);
    var state = ((ExternalReport) result).sourceState;
    assertThat(state).isNotNull();
    assertThat(state.getRoot()).isEqualTo(reportFile.getParent().toAbsolutePath().normalize());
    assertThat(state.getMarkers().keySet()).contains(reportFile.toAbsolutePath().normalize());
  }

  @Test
  void createExternalSourceEdtReportCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(EDT_EXTERNAL_SRC_FIXTURE, tempDir, "external-src");
    var reportFile = srcDir.resolve("ExternalReports")
      .resolve("ТестовыйВнешнийОтчет").resolve("ТестовыйВнешнийОтчет.mdo");

    // when
    var result = MDClasses.createExternalSource(reportFile);

    // then
    assertThat(result).isInstanceOf(ExternalReport.class);
    var state = ((ExternalReport) result).sourceState;
    assertThat(state).isNotNull();
    assertThat(state.getRoot()).isEqualTo(reportFile.getParent().toAbsolutePath().normalize());
    assertThat(state.getMarkers().keySet()).contains(reportFile.toAbsolutePath().normalize());
  }

  @Test
  void createExternalSourceDataProcessorCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC_FIXTURE, tempDir, "external-src");
    var processorFile = srcDir.resolve("epf").resolve("ТестоваяВнешняяОбработка.xml");

    // when
    var result = MDClasses.createExternalSource(processorFile);

    // then
    assertThat(result).isInstanceOf(ExternalDataProcessor.class);
    var state = ((ExternalDataProcessor) result).sourceState;
    assertThat(state).isNotNull();
    assertThat(state.getRoot()).isEqualTo(processorFile.getParent().toAbsolutePath().normalize());
    assertThat(state.getMarkers().keySet()).contains(processorFile.toAbsolutePath().normalize());
  }

  @Test
  void createExternalSourcesDesignerCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC_FIXTURE, tempDir, "external-src");
    var reportFile = srcDir.resolve("erf").resolve("ТестовыйВнешнийОтчет.xml");
    var processorFile = srcDir.resolve("epf").resolve("ТестоваяВнешняяОбработка.xml");

    // when
    var results = MDClasses.createExternalSources(srcDir);

    // then: метаданные чтения зафиксированы у каждого контейнера списка,
    // корень — каталог файла описания
    assertThat(results).hasSize(2);
    var roots = new HashSet<Path>();
    var markerFiles = new HashSet<Path>();
    for (var result : results) {
      var state = sourceStateOf(result);
      assertThat(state).as("метаданные чтения зафиксированы для %s", result.getClass().getSimpleName())
        .isNotNull();
      roots.add(state.getRoot());
      markerFiles.addAll(state.getMarkers().keySet());
    }
    assertThat(roots).containsExactlyInAnyOrder(
      reportFile.getParent().toAbsolutePath().normalize(),
      processorFile.getParent().toAbsolutePath().normalize());
    assertThat(markerFiles).contains(
      reportFile.toAbsolutePath().normalize(),
      processorFile.toAbsolutePath().normalize());
  }

  @Test
  void createExternalSourcesEdtCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(EDT_EXTERNAL_SRC_FIXTURE, tempDir, "external-src");
    var reportFile = srcDir.resolve("ExternalReports")
      .resolve("ТестовыйВнешнийОтчет").resolve("ТестовыйВнешнийОтчет.mdo");
    var processorFile = srcDir.resolve("ExternalDataProcessors")
      .resolve("ТестоваяВнешняяОбработка").resolve("ТестоваяВнешняяОбработка.mdo");

    // when
    var results = MDClasses.createExternalSources(srcDir);

    // then
    assertThat(results).hasSize(2);
    var roots = new HashSet<Path>();
    var markerFiles = new HashSet<Path>();
    for (var result : results) {
      var state = sourceStateOf(result);
      assertThat(state).as("метаданные чтения зафиксированы для %s", result.getClass().getSimpleName())
        .isNotNull();
      roots.add(state.getRoot());
      markerFiles.addAll(state.getMarkers().keySet());
    }
    assertThat(roots).containsExactlyInAnyOrder(
      reportFile.getParent().toAbsolutePath().normalize(),
      processorFile.getParent().toAbsolutePath().normalize());
    assertThat(markerFiles).contains(
      reportFile.toAbsolutePath().normalize(),
      processorFile.toAbsolutePath().normalize());
  }

  @Test
  void createConfigurationUnknownSourceBehaviorUnchanged(@TempDir Path tempDir) {
    // when / then: несуществующий путь — пустая конфигурация (FakeReader), без исключения
    var result = MDClasses.createConfiguration(tempDir.resolve("nonexistent"));
    assertThat(result).isSameAs(Configuration.EMPTY);

    // каталог, не являющийся корнем конфигурации/расширения
    var resultNotRoot = MDClasses.createConfiguration(tempDir);
    assertThat(resultNotRoot).isSameAs(Configuration.EMPTY);

    // Пустышка (EMPTY) не мутируется: источник существует (снимок маркеров успешен),
    // но состояние EMPTY портиться не должно: идентичность и чистота сохраняются
    assertThat(Configuration.EMPTY.sourceState).isNull();
  }

  @Test
  void createSolutionCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given: копия EDT-решения sol1 (три подпроекта: конфигурация и два расширения)
    var root = copyFixture(EDT_SOLUTION_FIXTURE, tempDir, "sol1");

    // when
    var solution = MDClasses.createSolution(root);

    // then
    assertThat(solution).isNotSameAs(Solution.EMPTY);
    var state = solution.getSourceState();
    assertThat(state).isNotNull();
    var normalizedRoot = root.toAbsolutePath().normalize();
    assertThat(state.getRoot()).isEqualTo(normalizedRoot);
    // маркеры покрывают файлы всех подпроектов решения: один обход дерева на всё решение
    assertThat(state.getMarkers().keySet())
      .contains(
        normalizedRoot.resolve("Конфигурация").resolve("src").resolve("Configuration").resolve("Configuration.mdo"),
        normalizedRoot.resolve("Расширение1").resolve("src").resolve("Configuration").resolve("Configuration.mdo"),
        normalizedRoot.resolve("Расширение2").resolve("src").resolve("Configuration").resolve("Configuration.mdo"),
        normalizedRoot.resolve("Конфигурация").resolve("src").resolve("Catalogs")
          .resolve("Справочник1").resolve("Справочник1.mdo"),
        normalizedRoot.resolve("Расширение1").resolve("src").resolve("Catalogs")
          .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo"));
  }

  @Test
  void createSolutionEmptySolutionKeepsSingletonClean(@TempDir Path tempDir) {
    // given: каталог без контейнеров конфигураций/расширений
    // when
    var solution = MDClasses.createSolution(tempDir);

    // then: пустышка (EMPTY) возвращается без мутаций — его sourceState не фиксируется
    assertThat(solution).isSameAs(Solution.EMPTY);
    assertThat(Solution.EMPTY.getSourceState()).isNull();
  }

  private static SourceState sourceStateOf(MDClass result) {
    if (result instanceof ExternalReport report) {
      return report.sourceState;
    }
    if (result instanceof ExternalDataProcessor processor) {
      return processor.sourceState;
    }
    return null;
  }

  private static Path copyFixture(Path fixture, Path tempDir, String targetName) throws IOException {
    var target = tempDir.resolve(targetName);
    PathUtils.copyDirectory(fixture, target);
    return target;
  }
}
