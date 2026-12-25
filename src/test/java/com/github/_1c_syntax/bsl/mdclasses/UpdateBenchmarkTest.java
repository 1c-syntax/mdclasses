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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Бенчмарк {@code Configuration.update()} на большом designer-паке
 * mdclasses_3_25 (168 файлов, ~4 МБ). Сценарии:
 * <ol>
 *   <li>(a) одно изменённое имя/объект: у файла объекта справочника меняется
 *       size-значение (25 → 125 — расходятся и размер файла, и маркер гарантированно);</li>
 *   <li>(b) массовое изменение ~10%: каждый 10-й файл объекта пака мутируется
 *       дописанными переводами строки (размер растёт — маркер расходится;
 *       семантика содержимого не меняется, замеряется стоимость перечитывания
 *       N объектов с дельтой и применением);</li>
 *   <li>(c) пустой прогон без мутаций: ожидание — пустой отчёт, стоимость только
 *       детекта (stat всех файлов).</li>
 * </ol>
 * Плюс грубая оценка памяти (подтверждение spec «≈ 1× модель + дельта»).
 * <p>
 * Методика: на каждый сценарий — своя копия пака в {@code @TempDir} и своя загрузка
 * конфигурации; 2 прогревочные итерации, затем 5 замеренных (медиана и минимум),
 * время — {@code System.nanoTime}; между итерация мутации откатываются (исходное
 * содержимое и mtime восстанавливаются), поэтому маркер расходится заново.
 * Методика оценки памяти (огрубление допустимо): {@code System.gc()} и
 * used = totalMemory() - freeMemory() до загрузки и после загрузки модели;
 * затем то же до и во время {@code update()} с дельтой. Значения включают
 * служебные аллокации JVM и ещё не собранный мусор (старые экземпляры объектов) —
 * это оценка порядка, а не точный пик (профайлер не используется).
 * <p>
 * Как запустить: снять аннотацию {@code @Disabled} с класса
 * (или запустить тесты точечно в IDE / через фильтр {@code --tests}).
 */
@Slf4j
@Disabled
class UpdateBenchmarkTest {

  private static final String PACK = "mdclasses_3_25";
  private static final String OBJECT_FILE_RELATIVE_PATH = "Catalogs/Справочник1.xml";

  /** Число прогревочных итераций до замеров */
  private static final int WARMUP_RUNS = 2;
  /** Число замеренных итераций */
  private static final int MEASURED_RUNS = 5;

  private static final String DESCRIPTION_LENGTH_25 = "<DescriptionLength>25</DescriptionLength>";
  private static final String DESCRIPTION_LENGTH_125 = "<DescriptionLength>125</DescriptionLength>";

  @Test
  void benchmarkSingleObjectChange(@TempDir Path tempDir) throws IOException {
    // given: копия пака; мутация одного файла объекта (25 → 125: меняется и размер,
    // и mtime — маркер расходится гарантированно)
    var configuration = loadCopiedPack(tempDir);
    var objectFile = configuration.getSourceState().getRoot().resolve(OBJECT_FILE_RELATIVE_PATH);
    var originalContent = Files.readString(objectFile);
    var originalMtime = Files.getLastModifiedTime(objectFile);
    assertThat(originalContent).contains(DESCRIPTION_LENGTH_25);
    var mutatedContent = originalContent.replace(DESCRIPTION_LENGTH_25, DESCRIPTION_LENGTH_125);

    // when: прогрев, затем замеренные итерации «мутация → update() → откат».
    // К мутации значения добавляется i переводов строк: размер мутации растёт с
    // каждой итерацией — после отката и повторной мутации маркер гарантированно
    // расходится по размеру, без зависимости от гранулярности mtime
    var times = new long[MEASURED_RUNS];
    for (var i = 0; i < WARMUP_RUNS + MEASURED_RUNS; i++) {
      Files.writeString(objectFile, mutatedContent + "\n".repeat(i));
      var start = System.nanoTime();
      var report = configuration.update();
      var elapsedNanos = System.nanoTime() - start;

      // sanity: мутация обнаружена и применена
      assertThat(report.hasErrors()).isFalse();
      assertThat(report.getChanges()).containsExactly(
        new UpdateReport.Change(
          MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));
      assertThat(findCatalog(configuration).getDescriptionLength()).isEqualTo(125);
      if (i >= WARMUP_RUNS) {
        times[i - WARMUP_RUNS] = elapsedNanos;
      }

      // откат мутации: исходное содержимое и mtime — маркер снова расходится
      Files.writeString(objectFile, originalContent);
      Files.setLastModifiedTime(objectFile, originalMtime);
    }

    Arrays.sort(times);
    LOGGER.info("бенчмарк (a) одно изменённое имя/объект ({}): update() медиана {} мс, мин {} мс "
        + "({} замеров)",
      PACK, millis(times[MEASURED_RUNS / 2]), millis(times[0]), MEASURED_RUNS);
  }

  @Test
  void benchmarkBulkChangeTenPercent(@TempDir Path tempDir) throws IOException {
    // given: копия пака; мутируется каждый 10-й файл объекта (~10% пака):
    // дописываются переводы строки — размер растёт (маркер расходится),
    // семантика содержимого не меняется
    var configuration = loadCopiedPack(tempDir);
    var configurationRoot = configuration.getSourceState().getRoot();
    var objectFiles = topLevelObjectFiles(configurationRoot);
    var mutatedFiles = new ArrayList<Path>();
    for (var i = 0; i < objectFiles.size(); i++) {
      if (i % 10 == 0) {
        mutatedFiles.add(objectFiles.get(i));
      }
    }
    assertThat(mutatedFiles).isNotEmpty();
    var originalBytes = new HashMap<Path, byte[]>();
    var originalMtimes = new HashMap<Path, FileTime>();
    for (var file : mutatedFiles) {
      originalBytes.put(file, Files.readAllBytes(file));
      originalMtimes.put(file, Files.getLastModifiedTime(file));
    }
    LOGGER.info("бенчмарк (b) {} файлов объекта, мутируется {} (~10%)",
      objectFiles.size(), mutatedFiles.size());

    // when: прогрев, затем замеренные итерации «мутация → update() → откат».
    // На итерации i дописывается i+1 переводов строки: размер мутации растёт —
    // после отката и повторной мутации маркер гарантированно расходится по размеру,
    // без зависимости от гранулярности mtime
    var times = new long[MEASURED_RUNS];
    for (var i = 0; i < WARMUP_RUNS + MEASURED_RUNS; i++) {
      var newlineRun = new byte[i + 1];
      Arrays.fill(newlineRun, (byte) '\n');
      for (var file : mutatedFiles) {
        Files.write(file, newlineRun, StandardOpenOption.APPEND);
      }
      var start = System.nanoTime();
      var report = configuration.update();
      var elapsedNanos = System.nanoTime() - start;

      // sanity: все мутированные объекты перечитаны, ошибок нет
      assertThat(report.hasErrors()).isFalse();
      assertThat(report.getChanges()).hasSize(mutatedFiles.size());
      assertThat(report.getChanges()).allSatisfy(change ->
        assertThat(change.kind()).isEqualTo(UpdateReport.Kind.RELOADED));
      if (i >= WARMUP_RUNS) {
        times[i - WARMUP_RUNS] = elapsedNanos;
      }

      // откат мутации: исходное содержимое и mtime
      for (var file : mutatedFiles) {
        Files.write(file, originalBytes.get(file));
        Files.setLastModifiedTime(file, originalMtimes.get(file));
      }
    }

    Arrays.sort(times);
    LOGGER.info("бенчмарк (b) массовое изменение ~10% ({}): update() медиана {} мс, мин {} мс "
        + "({} замеров)",
      PACK, millis(times[MEASURED_RUNS / 2]), millis(times[0]), MEASURED_RUNS);
  }

  @Test
  void benchmarkEmptyRun(@TempDir Path tempDir) throws IOException {
    // given: копия пака без мутаций — все маркеры свежи после чтения
    var configuration = loadCopiedPack(tempDir);

    // when: прогрев, затем замеренные прогоны update() (ожидание — пустой отчёт,
    // стоимость только детекта: stat всех файлов)
    var times = new long[MEASURED_RUNS];
    for (var i = 0; i < WARMUP_RUNS + MEASURED_RUNS; i++) {
      var start = System.nanoTime();
      var report = configuration.update();
      var elapsedNanos = System.nanoTime() - start;

      assertThat(report.isEmpty()).isTrue();
      if (i >= WARMUP_RUNS) {
        times[i - WARMUP_RUNS] = elapsedNanos;
      }
    }

    Arrays.sort(times);
    LOGGER.info("бенчмарк (c) пустой прогон ({}): update() медиана {} мс, мин {} мс "
        + "({} замеров)",
      PACK, millis(times[MEASURED_RUNS / 2]), millis(times[0]), MEASURED_RUNS);
  }

  @Test
  void estimateMemoryFootprint(@TempDir Path tempDir) throws IOException {
    // грубая методика (см. javadoc класса): System.gc() + used = totalMemory() - freeMemory();
    // значения включают служебные аллокации JVM и не собранный мусор — оценка порядка.
    // Двойной вызов gc — перед каждой базовой точкой (первый вызов может быть
    // недостаточным для полной сборки мусора предыдущих тестов в общем JVM)
    System.gc();
    System.gc();
    var usedBeforeLoad = usedMemory();

    var configuration = loadCopiedPack(tempDir);

    System.gc();
    System.gc();
    var usedAfterLoad = usedMemory();
    var modelFootprint = usedAfterLoad - usedBeforeLoad;

    // мутация одного объекта — дельта-обновление с перечитыванием и применением
    var objectFile = configuration.getSourceState().getRoot().resolve(OBJECT_FILE_RELATIVE_PATH);
    var originalContent = Files.readString(objectFile);
    var originalMtime = Files.getLastModifiedTime(objectFile);
    Files.writeString(objectFile, originalContent.replace(DESCRIPTION_LENGTH_25, DESCRIPTION_LENGTH_125));

    System.gc();
    System.gc();
    var usedBeforeUpdate = usedMemory();
    var start = System.nanoTime();
    var report = configuration.update();
    var elapsedNanos = System.nanoTime() - start;
    var usedAfterUpdate = usedMemory();
    var updateDelta = usedAfterUpdate - usedBeforeUpdate;

    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).isNotEmpty();

    // откат мутации
    Files.writeString(objectFile, originalContent);
    Files.setLastModifiedTime(objectFile, originalMtime);

    var runtime = Runtime.getRuntime();
    LOGGER.info("память ({}): модель ≈ {} МБ (до загрузки {} МБ, после загрузки {} МБ); "
        + "дельта за время update() с дельтой ≈ {} МБ (до {} МБ, после {} МБ, {} мс); "
        + "heap total/max = {} / {} МБ; огрубление: без профайлера, "
        + "включая не собранный мусор",
      PACK,
      String.format("%.1f", modelFootprint / 1_048_576.0),
      String.format("%.1f", usedBeforeLoad / 1_048_576.0),
      String.format("%.1f", usedAfterLoad / 1_048_576.0),
      String.format("%.1f", updateDelta / 1_048_576.0),
      String.format("%.1f", usedBeforeUpdate / 1_048_576.0),
      String.format("%.1f", usedAfterUpdate / 1_048_576.0),
      millis(elapsedNanos),
      String.format("%.1f", runtime.totalMemory() / 1_048_576.0),
      String.format("%.1f", runtime.maxMemory() / 1_048_576.0));
  }

  private static Configuration loadCopiedPack(Path tempDir) throws IOException {
    var packRoot = tempDir.resolve(PACK);
    PathUtils.copyDirectory(Path.of("src", "test", "resources", "ext", "designer", PACK), packRoot);
    return MDClasses.createConfigurations(packRoot, MDCReadSettings.TRACK_CHANGES).stream()
      .filter(Configuration.class::isInstance)
      .map(Configuration.class::cast)
      .findFirst()
      .orElseThrow();
  }

  /**
   * Файлы объектов верхнего уровня: {@code <Раздел>/<Имя>.xml} непосредственно
   * в корне конфигурации. Файл конфигурации исключается — это не объект.
   */
  private static List<Path> topLevelObjectFiles(Path configurationRoot) throws IOException {
    try (var paths = Files.walk(configurationRoot, 2)) {
      return paths.filter(Files::isRegularFile)
        .filter(file -> file.getFileName().toString().endsWith(".xml"))
        .filter(file -> !"Configuration.xml".equals(file.getFileName().toString()))
        .sorted()
        .toList();
    }
  }

  private static Catalog findCatalog(Configuration configuration) {
    return configuration.getCatalogs().stream()
      .filter(catalog -> "Справочник1".equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }

  private static long usedMemory() {
    var runtime = Runtime.getRuntime();
    return runtime.totalMemory() - runtime.freeMemory();
  }

  private static String millis(long nanos) {
    return String.format("%.3f", nanos / 1_000_000.0);
  }
}
