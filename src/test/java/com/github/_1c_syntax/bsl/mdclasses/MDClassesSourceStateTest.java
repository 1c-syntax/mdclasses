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
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Методы чтения {@link MDClasses} фиксируют {@link SourceState} в контейнерах
 * при включённой опции {@link MDCReadSettings#trackChanges()} (поле package-private,
 * тест в том же пакете читает его напрямую); без опции — простое сканирование
 * без кеша изменений. Базовое состояние не фиксируется, если источник дескриптора
 * расходится с источником корня: явный EDT-дескриптор в корне, определяемом как
 * Конфигуратор, — update() завершается ошибкой до дельты, модель нетронута;
 * в чистом EDT-проекте состояние фиксируется, изменение объекта перечитывается.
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
  void createConfigurationDesignerCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyFixture(DESIGNER_CF_FIXTURE, tempDir, "cf");

    // when
    var result = MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);

    // then
    assertThat(result).isInstanceOf(Configuration.class);
    var state = ((Configuration) result).sourceState;
    assertThat(state).isNotNull();
    var normalizedRoot = root.toAbsolutePath().normalize();
    assertThat(state.getRoot()).isEqualTo(normalizedRoot);
    assertThat(state.getMarkers())
      .containsKey(normalizedRoot.resolve("Configuration.xml"));
  }

  @Test
  void createConfigurationEdtCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyFixture(EDT_CONFIGURATION_FIXTURE, tempDir, "configuration");

    // when
    var result = MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);

    // then
    assertThat(result).isInstanceOf(Configuration.class);
    var state = ((Configuration) result).sourceState;
    assertThat(state).isNotNull();
    var normalizedRoot = root.toAbsolutePath().normalize();
    assertThat(state.getRoot()).isEqualTo(normalizedRoot);
    assertThat(state.getMarkers())
      .containsKey(normalizedRoot.resolve("src").resolve("Configuration").resolve("Configuration.mdo"));
  }

  @Test
  void createConfigurationFromFileNormalizesRootToParent(@TempDir Path tempDir) throws IOException {
    // given: путь-файл конфигурации (а не каталог)
    var root = copyFixture(DESIGNER_CF_FIXTURE, tempDir, "cf");
    var configurationFile = root.resolve("Configuration.xml");

    // when
    var result = MDClasses.createConfiguration(configurationFile, MDCReadSettings.TRACK_CHANGES);

    // then: корень — родитель файла
    assertThat(result).isInstanceOf(Configuration.class);
    var state = ((Configuration) result).sourceState;
    assertThat(state).isNotNull();
    assertThat(state.getRoot()).isEqualTo(root.toAbsolutePath().normalize());
    assertThat(state.getMarkers())
      .containsKey(root.toAbsolutePath().normalize().resolve("Configuration.xml"));
  }

  @Test
  void createConfigurationEdtFileNormalizesRootToProject(@TempDir Path tempDir) throws IOException {
    // given: путь к файлу конфигурации EDT (а не к каталогу)
    var root = copyFixture(EDT_CONFIGURATION_FIXTURE, tempDir, "configuration");
    var configurationFile = root.resolve("src").resolve("Configuration").resolve("Configuration.mdo");

    // when
    var result = MDClasses.createConfiguration(configurationFile, MDCReadSettings.TRACK_CHANGES);

    // then: корень — каталог проекта, тот же корень, который выводит EDTReader
    assertThat(result).isInstanceOf(Configuration.class);
    var state = ((Configuration) result).sourceState;
    assertThat(state).isNotNull();
    var normalizedRoot = root.toAbsolutePath().normalize();
    assertThat(state.getRoot()).isEqualTo(normalizedRoot);
    // маркеры покрывают не только файл конфигурации, но и деревья объектов проекта
    assertThat(state.getMarkers())
      .containsKeys(
        configurationFile.toAbsolutePath().normalize(),
        normalizedRoot.resolve("src").resolve("HTTPServices").resolve("HTTPСервис1").resolve("HTTPСервис1.mdo"),
        normalizedRoot.resolve("src").resolve("HTTPServices").resolve("HTTPСервис1").resolve("Module.bsl"));
  }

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
    var root = copyFixture(EDT_CONFIGURATION_FIXTURE, tempDir, "cfg");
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

  @Test
  void createExternalSourceDesignerReportCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC_FIXTURE, tempDir, "external-src");
    var reportFile = srcDir.resolve("erf").resolve("ТестовыйВнешнийОтчет.xml");

    // when
    var result = MDClasses.createExternalSource(reportFile, MDCReadSettings.TRACK_CHANGES);

    // then: корень — каталог файла
    assertThat(result).isInstanceOf(ExternalReport.class);
    var state = ((ExternalReport) result).sourceState;
    assertThat(state).isNotNull();
    assertThat(state.getRoot()).isEqualTo(reportFile.getParent().toAbsolutePath().normalize());
    assertThat(state.getMarkers()).containsKey(reportFile.toAbsolutePath().normalize());
  }

  @Test
  void createExternalSourceWithBrokenNeighborConfigurationReturnsModelWithoutState(@TempDir Path tempDir) throws IOException {
    // given: валидный внешний отчёт Конфигуратора и битый Configuration.xml
    // соседнего формата в том же корне: обход дерева при фиксации состояния
    // наталкивается на исключение парсера состава
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC_FIXTURE, tempDir, "external-src");
    var erfDir = srcDir.resolve("erf");
    Files.writeString(erfDir.resolve("Configuration.xml"), "не xml вовсе <<<");
    var reportFile = erfDir.resolve("ТестовыйВнешнийОтчет.xml");

    // when
    var result = MDClasses.createExternalSource(reportFile, MDCReadSettings.TRACK_CHANGES);

    // then: успешно прочитанная модель возвращается, маркеры не фиксируются
    assertThat(result).isInstanceOf(ExternalReport.class);
    assertThat(sourceStateOf(result)).isNull();

    // и: update() без состояния возвращает ошибку в отчёте
    var report = ((ExternalReport) result).update();
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
  }

  @Test
  void createExternalSourceEdtReportCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(EDT_EXTERNAL_SRC_FIXTURE, tempDir, "external-src");
    var reportFile = srcDir.resolve("ExternalReports")
      .resolve("ТестовыйВнешнийОтчет").resolve("ТестовыйВнешнийОтчет.mdo");

    // when
    var result = MDClasses.createExternalSource(reportFile, MDCReadSettings.TRACK_CHANGES);

    // then
    assertThat(result).isInstanceOf(ExternalReport.class);
    var state = ((ExternalReport) result).sourceState;
    assertThat(state).isNotNull();
    assertThat(state.getRoot()).isEqualTo(reportFile.getParent().toAbsolutePath().normalize());
    assertThat(state.getMarkers()).containsKey(reportFile.toAbsolutePath().normalize());
  }

  @Test
  void createExternalSourceDataProcessorCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC_FIXTURE, tempDir, "external-src");
    var processorFile = srcDir.resolve("epf").resolve("ТестоваяВнешняяОбработка.xml");

    // when
    var result = MDClasses.createExternalSource(processorFile, MDCReadSettings.TRACK_CHANGES);

    // then
    assertThat(result).isInstanceOf(ExternalDataProcessor.class);
    var state = ((ExternalDataProcessor) result).sourceState;
    assertThat(state).isNotNull();
    assertThat(state.getRoot()).isEqualTo(processorFile.getParent().toAbsolutePath().normalize());
    assertThat(state.getMarkers()).containsKey(processorFile.toAbsolutePath().normalize());
  }

  @Test
  void createExternalSourcesDesignerCapturesSourceState(@TempDir Path tempDir) throws IOException {
    // given
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC_FIXTURE, tempDir, "external-src");
    var reportFile = srcDir.resolve("erf").resolve("ТестовыйВнешнийОтчет.xml");
    var processorFile = srcDir.resolve("epf").resolve("ТестоваяВнешняяОбработка.xml");

    // when
    var results = MDClasses.createExternalSources(srcDir, MDCReadSettings.TRACK_CHANGES);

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
    var results = MDClasses.createExternalSources(srcDir, MDCReadSettings.TRACK_CHANGES);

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
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);

    // then
    assertThat(solution).isNotSameAs(Solution.EMPTY);
    var state = solution.getSourceState();
    assertThat(state).isNotNull();
    var normalizedRoot = root.toAbsolutePath().normalize();
    assertThat(state.getRoot()).isEqualTo(normalizedRoot);
    // маркеры покрывают файлы всех подпроектов решения: один обход дерева на всё решение
    assertThat(state.getMarkers())
      .containsKeys(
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

  @Test
  void createConfigurationWithoutTrackChangesDoesNotCaptureSourceState(@TempDir Path tempDir) throws IOException {
    // given: простое чтение без опции отслеживания изменений
    var root = copyFixture(DESIGNER_CF_FIXTURE, tempDir, "cf");

    // when
    var result = MDClasses.createConfiguration(root);

    // then: кеш состояния не создаётся — режим простого сканирования
    assertThat(result).isInstanceOf(Configuration.class);
    var configuration = (Configuration) result;
    assertThat(configuration.sourceState).isNull();

    // update() без зафиксированного состояния — ошибка в отчёте, модель не мутируется
    var report = configuration.update();
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors().get(0).message()).contains("не читался с диска");
    assertThat(configuration.getCatalogs()).as("модель не мутирована").isNotEmpty();
  }

  @Test
  void createSolutionWithoutTrackChangesDoesNotCaptureSourceState(@TempDir Path tempDir) throws IOException {
    // given: простое чтение решения без опции отслеживания изменений
    var root = copyFixture(EDT_SOLUTION_FIXTURE, tempDir, "sol1");

    // when
    var solution = MDClasses.createSolution(root);

    // then: кеш состояния решения не создаётся
    assertThat(solution).isNotSameAs(Solution.EMPTY);
    assertThat(solution.getSourceState()).isNull();

    // update() без зафиксированного состояния — ошибка в отчёте без мутаций
    var report = solution.update();
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors().get(0).message()).contains("не читалось с диска");
  }

  @Test
  void createExternalSourceWithoutTrackChangesDoesNotCaptureSourceState(@TempDir Path tempDir) throws IOException {
    // given: простое чтение внешнего отчёта без опции отслеживания изменений
    var srcDir = copyFixture(DESIGNER_EXTERNAL_SRC_FIXTURE, tempDir, "external-src");
    var reportFile = srcDir.resolve("erf").resolve("ТестовыйВнешнийОтчет.xml");

    // when
    var result = MDClasses.createExternalSource(reportFile);

    // then: кеш состояния не создаётся, update() — ошибка в отчёте
    assertThat(result).isInstanceOf(ExternalReport.class);
    var report = (ExternalReport) result;
    assertThat(report.sourceState).isNull();

    var updateReport = report.update();
    assertThat(updateReport.hasErrors()).isTrue();
    assertThat(updateReport.getChanges()).isEmpty();
    assertThat(updateReport.getErrors().get(0).message()).contains("не читался с диска");
  }

  private static @Nullable SourceState sourceStateOf(MDClass result) {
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

  /**
   * Смешанное дерево: полная копия фикстуры Конфигуратора и дерево EDT в одном
   * каталоге (коллизий нет: Конфигуратор — Configuration.xml и каталоги групп
   * во множественном числе, EDT — src/, unknown/, DT-INF/), затем из скопированного
   * файла состава Конфигуратора удаляются три записи ChildObjects
   */
  private static Path copyMixedTree(Path tempDir) throws IOException {
    var root = tempDir.resolve("mixed");
    PathUtils.copyDirectory(DESIGNER_CF_FIXTURE, root);
    PathUtils.copyDirectory(EDT_CONFIGURATION_FIXTURE, root);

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
}
