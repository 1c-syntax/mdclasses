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
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.aggregator.ArgumentsAccessor;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Тест-исследование стратегии детекта по маркерам: стоимость детекта
 * через {@link SourceState#capture} (stat всех файлов дерева + чтение состава)
 * против хэширования содержимого всех файлов (SHA-256), а также два сценария
 * поведения маркера mtime+size:
 * <ol>
 *   <li>«touch без изменений»: сдвинут только mtime (размер и содержимое прежние) —
 *       маркер расходится, ложное срабатывание, {@code update()} перечитывает объект;
 *       замеряется стоимость этого перечитывания;</li>
 *   <li>«смена содержимого при сохранении размера и mtime»: посимвольная замена той
 *       же длины + восстановление исходного mtime — маркер совпадает, ложный пропуск,
 *       {@code update()} возвращает пустой отчёт. Демонстрация детерминированная:
 *       хэши содержимого до и после мутации различаются, а маркер совпадает.</li>
 * </ol>
 * Паки замеров (оригиналы только читаются; любые мутации — на копиях в {@code @TempDir}):
 * designer mdclasses_3_25, mdclasses_3_27, mdclasses_5_1; edt mdclasses_3_25.
 * Методика: 2 прогревочные итерации, затем 5 замеренных (медиана и минимум),
 * время — {@code System.nanoTime}; результаты логируются через LOGGER.info.
 * <p>
 * Как запустить: снять аннотацию {@code @Disabled} с класса
 * (или запустить тесты точечно в IDE / через фильтр {@code --tests}).
 */
@Slf4j
@Disabled
class UpdateDetectionStrategyTest {

  /** Число прогревочных итераций до замеров (JIT, загрузка классов, page cache) */
  private static final int WARMUP_RUNS = 2;
  /** Число замеренных итераций */
  private static final int MEASURED_RUNS = 5;

  private static final String OBJECT_FILE_RELATIVE_PATH = "Catalogs/Справочник1.xml";

  @ParameterizedTest
  @CsvSource({
    "false, mdclasses_3_25",
    "false, mdclasses_3_27",
    "false, mdclasses_5_1",
    "true, mdclasses_3_25"
  })
  void detectCostVersusSha256(ArgumentsAccessor argumentsAccessor) throws IOException {
    // given: корень дерева исходников пака (только чтение оригиналов)
    var isEDT = argumentsAccessor.getBoolean(0);
    var pack = argumentsAccessor.getString(1);
    var root = packRoot(isEDT, pack);
    var stats = treeStats(root);

    // when: прогрев, затем замеренные прогоны обеих стратегий
    SourceState.capture(root, MDCReadSettings.DEFAULT);
    sha256AllFiles(root);
    var captureTimes = timeRuns(MEASURED_RUNS, () -> SourceState.capture(root, MDCReadSettings.DEFAULT));
    var shaTimes = timeRuns(MEASURED_RUNS, () -> sha256AllFiles(root));

    Arrays.sort(captureTimes);
    Arrays.sort(shaTimes);
    var captureMedian = captureTimes[MEASURED_RUNS / 2];
    var captureMin = captureTimes[0];
    var shaMedian = shaTimes[MEASURED_RUNS / 2];
    var shaMin = shaTimes[0];

    // then: маркеры покрывают все регулярные файлы дерева (сверка объёма обхода)
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);
    assertThat(state.getMarkers()).hasSize((int) stats.files());

    LOGGER.info("пак {}{} ({} файлов, {} байт): capture медиана {} мс / мин {} мс; "
        + "SHA-256 медиана {} мс / мин {} мс; отношение медиан SHA/capture = {}",
      isEDT ? "edt/" : "designer/", pack, stats.files(), stats.bytes(),
      millis(captureMedian), millis(captureMin), millis(shaMedian), millis(shaMin),
      String.format("%.2f", shaMedian / (double) captureMedian));
  }

  @Test
  void touchWithoutChangesTriggersFalseReload(@TempDir Path tempDir) throws IOException {
    // given: копия большого designer-пака; у файла объекта меняется только mtime —
    // размер и содержимое прежние, маркер (mtime+size) расходится
    var root = copyDesignerPack(tempDir, "mdclasses_3_25");
    var configuration = loadConfiguration(root);
    var objectFile = configuration.getSourceState().getRoot().resolve(OBJECT_FILE_RELATIVE_PATH);
    var originalMtime = Files.getLastModifiedTime(objectFile);
    var originalHash = sha256Hex(Files.readAllBytes(objectFile));
    var oldCatalog = findCatalog(configuration);

    // when: на каждой итерации — touch, update() (ложное срабатывание → перечитывание
    // объекта), откат mtime (маркер снова расходится — следующая итерация повторяема).
    // Значения mtime инкрементальные: расхождение маркера гарантировано без зависимости
    // от гранулярности времени
    var baseMtime = originalMtime.toMillis();
    var times = new long[MEASURED_RUNS];
    for (var i = 0; i < WARMUP_RUNS + MEASURED_RUNS; i++) {
      Files.setLastModifiedTime(objectFile, FileTime.fromMillis(baseMtime + (i + 1L) * 1_000));
      assertThat(configuration.getSourceState().isCurrent(objectFile)).isFalse();
      // расхождение только по mtime: размер совпадает с маркером
      assertThat(configuration.getSourceState().markerOf(objectFile).size())
        .isEqualTo(Files.size(objectFile));

      var start = System.nanoTime();
      var report = configuration.update();
      var elapsedNanos = System.nanoTime() - start;

      // then: факт ложного срабатывания зафиксирован — отчёт непустой,
      // объект перечитан (новый экземпляр)
      assertThat(report.hasErrors()).isFalse();
      assertThat(report.getChanges()).containsExactly(
        new UpdateReport.Change(
          MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));
      if (i >= WARMUP_RUNS) {
        times[i - WARMUP_RUNS] = elapsedNanos;
      }
      Files.setLastModifiedTime(objectFile, originalMtime);
    }

    // и: содержимое файла не менялось — срабатывание было ложным
    assertThat(findCatalog(configuration)).isNotSameAs(oldCatalog);
    assertThat(sha256Hex(Files.readAllBytes(objectFile))).isEqualTo(originalHash);

    Arrays.sort(times);
    LOGGER.info("touch без изменений (mdclasses_3_25): ложное срабатывание подтверждено; "
        + "стоимость перечитывания объекта с дельтой и применением: медиана {} мс, мин {} мс "
        + "({} замеров)",
      millis(times[MEASURED_RUNS / 2]), millis(times[0]), MEASURED_RUNS);
  }

  @Test
  void sameSizeContentChangeWithRestoredMtimeIsFalseNegative(@TempDir Path tempDir) throws IOException {
    // given: копия большого designer-пака
    var root = copyDesignerPack(tempDir, "mdclasses_3_25");
    var configuration = loadConfiguration(root);
    var objectFile = configuration.getSourceState().getRoot().resolve(OBJECT_FILE_RELATIVE_PATH);
    var originalMtime = Files.getLastModifiedTime(objectFile);
    var originalSize = Files.size(objectFile);
    var originalHash = sha256Hex(Files.readAllBytes(objectFile));
    var oldCatalog = findCatalog(configuration);
    assertThat(oldCatalog.getDescriptionLength()).isEqualTo(25);

    // when: посимвольная мутация той же длины в байтах — первая ASCII-цифра
    // заменяется следующей (9 переходит в 0); размер не меняется.
    // Исходный mtime восстановлен — маркер (mtime+size) совпадает с состоянием на диске
    Files.write(objectFile, shiftFirstDigit(Files.readAllBytes(objectFile)));
    Files.setLastModifiedTime(objectFile, originalMtime);

    // then: детерминированные факты — содержимое изменено (хэши различаются),
    // а размер и маркер совпадают: детект по mtime+size изменение не видит
    assertThat(Files.size(objectFile)).isEqualTo(originalSize);
    assertThat(sha256Hex(Files.readAllBytes(objectFile))).isNotEqualTo(originalHash);
    assertThat(configuration.getSourceState().isCurrent(objectFile)).isTrue();

    // ложный пропуск: update() слеп к изменению — пустой отчёт
    var report = configuration.update();
    assertThat(report.isEmpty()).isTrue();

    // и: модель устарела — объект не перечитан (тот же экземпляр, старые данные)
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
    assertThat(oldCatalog.getDescriptionLength()).isEqualTo(25);
    LOGGER.info("контент при том же размере и mtime: ложный пропуск подтверждён — "
      + "update() вернул пустой отчёт, объект не перечитан");
  }

  /**
   * Корень дерева исходников пака — совпадает с корнем, который {@link SourceState}
   * получает при реальном чтении (designer: родительский каталог файла конфигурации;
   * edt: три уровня вверх от файла конфигурации).
   */
  private static Path packRoot(boolean isEDT, String pack) {
    return isEDT
      ? Path.of("src", "test", "resources", "ext", "edt", pack, "configuration")
      : Path.of("src", "test", "resources", "ext", "designer", pack, "src", "cf");
  }

  private static Path copyDesignerPack(Path tempDir, String pack) throws IOException {
    var root = tempDir.resolve(pack);
    PathUtils.copyDirectory(Path.of("src", "test", "resources", "ext", "designer", pack), root);
    return root;
  }

  private static Configuration loadConfiguration(Path packRoot) {
    return MDClasses.createConfigurations(packRoot, MDCReadSettings.TRACK_CHANGES).stream()
      .filter(Configuration.class::isInstance)
      .map(Configuration.class::cast)
      .findFirst()
      .orElseThrow();
  }

  private static Catalog findCatalog(Configuration configuration) {
    return configuration.getCatalogs().stream()
      .filter(catalog -> "Справочник1".equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }

  /** Статистика дерева: число регулярных файлов и суммарный размер в байтах */
  private record TreeStats(long files, long bytes) {
  }

  private static TreeStats treeStats(Path root) throws IOException {
    try (var paths = Files.walk(root)) {
      var files = paths.filter(Files::isRegularFile).toList();
      long bytes = 0;
      for (var file : files) {
        bytes += Files.size(file);
      }
      return new TreeStats(files.size(), bytes);
    }
  }

  /**
   * SHA-256 хэш содержимого ВСЕХ файлов дерева (один дайджест по конкатенации).
   * Возвращает первый байт дайджеста — контрольное значение от dead code elimination.
   */
  private static int sha256AllFiles(Path root) {
    try {
      var digest = MessageDigest.getInstance("SHA-256");
      List<Path> files;
      try (var paths = Files.walk(root)) {
        files = paths.filter(Files::isRegularFile).sorted().toList();
      }
      for (var file : files) {
        digest.update(Files.readAllBytes(file));
      }
      return digest.digest()[0];
    } catch (IOException | NoSuchAlgorithmException e) {
      throw new IllegalStateException("Не удалось вычислить SHA-256 дерева: " + root, e);
    }
  }

  /** Прогон операции с замером времени (System.nanoTime); массив длительностей */
  private static long[] timeRuns(int runs, Runnable operation) {
    var times = new long[runs];
    for (var i = 0; i < runs; i++) {
      var start = System.nanoTime();
      operation.run();
      times[i] = System.nanoTime() - start;
    }
    return times;
  }

  /**
   * Мутация той же длины в байтах: первая ASCII-цифра заменяется следующей
   * (9 переходит в 0). Число байтов не меняется.
   */
  private static byte[] shiftFirstDigit(byte[] bytes) {
    var mutated = bytes.clone();
    for (var i = 0; i < mutated.length; i++) {
      var digit = mutated[i];
      if (digit >= '0' && digit <= '9') {
        mutated[i] = (byte) (digit == '9' ? '0' : digit + 1);
        break;
      }
    }
    return mutated;
  }

  private static String sha256Hex(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 недоступен", e);
    }
  }

  private static String millis(long nanos) {
    return String.format("%.3f", nanos / 1_000_000.0);
  }
}
