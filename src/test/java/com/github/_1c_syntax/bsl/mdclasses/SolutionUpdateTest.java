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
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code Solution.update()} — обновление компонентов решения и повторное слияние.
 * <p>
 * Кейсы: (1) мутация объекта расширения → отчёт RELOADED, повторное слияние со свежими
 * данными (типизированный список и кэширующий геттер), provenance свежеет, идентичность
 * Solution сохраняется; (2) добавление подпроекта расширения → перечитывание
 * состава, новый ext в списке (дописывается в конец), участвует в слиянии,
 * маркеры покрывают новый подпроект; (3) удаление подпроекта расширения → ext
 * исключён из состава, его объекты и изменения исчезли из объединённой
 * конфигурации; (4) обновление без изменений → пустой отчёт, модель не мутируется;
 * (5) защитная проверка {@code Solution.EMPTY} / Solution без SourceState → отчёт с ошибкой,
 * модель не мутируется (обе сигнатуры update); (6) явный список путей → маршрутизация
 * по корням контейнеров; (7) путь вне всех контейнеров → ошибка в отчёте, подмена
 * полей не происходит (атомарность замены).
 * Мутации ФС — только на копиях EDT-фикстура sol1 в {@code @TempDir}.
 */
class SolutionUpdateTest {

  private static final Path SOL1_FIXTURE = Path.of("src", "test", "resources", "solutions", "sol1");

  private static final MdoReference CATALOG3_REF = MdoReference.create(MDOType.CATALOG, "Расш1_Справочник3");

  @Test
  void updateReMergesMutatedExtensionObject(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1; мутация объекта расширения (25 → 125:
    // меняется и mtime, и размер файла — маркер расходится гарантированно)
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var oldMerged = solution.getMergedConfiguration();
    var oldCatalog = findCatalog(oldMerged, "Расш1_Справочник3");
    assertThat(oldCatalog.getDescriptionLength()).isEqualTo(25);
    var oldProvenance = solution.getProvenance();
    var oldExtensions = solution.getExtensions();

    var objectFile = root.resolve("Расширение1").resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<descriptionLength>25</descriptionLength>", "<descriptionLength>125</descriptionLength>"));

    // when
    var report = solution.update();

    // then: отчёт — RELOADED изменённого объекта расширения, ошибок нет
    // (встроенный <languages> входит в состав и переиспользуется: в отчёте
    // не фигурирует — см. ConfigurationExtensionUpdateTest)
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(CATALOG3_REF, UpdateReport.Kind.RELOADED));

    // и: идентичность Solution сохранена (обновление на месте),
    // объединённая конфигурация — НОВЫЙ экземпляр со свежими данными
    assertThat(solution).isNotNull();
    assertThat(solution.getMergedConfiguration()).isNotSameAs(oldMerged);
    var freshCatalog = findCatalog(solution.getMergedConfiguration(), "Расш1_Справочник3");
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.getDescriptionLength()).isEqualTo(125);
    // данные старого экземпляра не перезаписаны
    assertThat(oldCatalog.getDescriptionLength()).isEqualTo(25);

    // и: кэширующий геттер отдаёт тот же свежий объект (managed-кэши свежие)
    var foundByRef = solution.findChild(CATALOG3_REF).orElseThrow();
    assertThat(foundByRef).isSameAs(freshCatalog);
    assertThat(((Catalog) foundByRef).getDescriptionLength()).isEqualTo(125);

    // и: provenance свежий: владелец изменённого объекта — Расширение1, карта новая
    var ext1 = findExtension(solution, "Расширение1");
    assertThat(solution.getOwnerRef(CATALOG3_REF)).isEqualTo(ext1.getMdoReference());
    assertThat(solution.getProvenance()).isNotSameAs(oldProvenance);

    // и: состав решения не менялся, но список — новый экземпляр (подмена полей)
    assertThat(solution.getExtensions()).hasSize(oldExtensions.size());
    assertThat(solution.getExtensions()).isNotSameAs(oldExtensions);

    // и: маркеры обновлены и на уровне решения, и на уровне контейнера
    assertThat(solution.getSourceState().isCurrent(objectFile)).isTrue();
    assertThat(ext1.getSourceState().isCurrent(objectFile)).isTrue();
  }

  @Test
  void updateDiscoversNewExtensionSubproject(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1; добавлен подпроект расширения Расширение3 —
    // копия Расширение1 (в файле конфигурации копии исправлены uuid и имя;
    // имена дочерних объектов сохранены — новое расширение модифицирует те же объекты)
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var oldMerged = solution.getMergedConfiguration();
    var oldExtensions = solution.getExtensions();
    assertThat(oldExtensions).hasSize(2);

    var ext3Dir = root.resolve("Расширение3");
    PathUtils.copyDirectory(root.resolve("Расширение1"), ext3Dir);
    var ext3ConfigFile = ext3Dir.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
    Files.writeString(ext3ConfigFile, Files.readString(ext3ConfigFile)
      .replace("49b29d30-70f0-4b31-a6b9-5058e55510f2", UUID.randomUUID().toString())
      .replace("<name>Расширение1</name>", "<name>Расширение3</name>")
      .replace("<value>Расширение1</value>", "<value>Расширение3</value>"));

    // when: на диске не изменилось ни одного известного файла — детект пуст,
    // новый подпроект обнаруживается перечитыванием состава расширений
    var report = solution.update();

    // then: отчёт — изменение состава: новое расширение (ссылка самого расширения)
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.CONFIGURATION, "Расширение3"),
        UpdateReport.Kind.CREATED));

    // и: новое расширение дописано в конец списка (применяется последним при слиянии),
    // список — новый экземпляр (подмена полей)
    assertThat(solution.getExtensions()).hasSize(3);
    assertThat(solution.getExtensions()).isNotSameAs(oldExtensions);
    var ext3 = findExtension(solution, "Расширение3");
    assertThat(solution.getExtensions().getLast()).isSameAs(ext3);

    // и: новое расширение участвует в слиянии: модифицирует те же объекты,
    // что и Расширение1 (владелец — Расширение1, модификация — от Расширение3)
    var ext1Ref = findExtension(solution, "Расширение1").getMdoReference();
    var provenance = solution.getProvenance(CATALOG3_REF);
    assertThat(provenance).isNotNull();
    assertThat(provenance.getOwnerRef()).isEqualTo(ext1Ref);
    assertThat(provenance.getModifiedByExtensionRefs()).contains(ext3.getMdoReference());

    // и: объединённая конфигурация — новый экземпляр (повторное слияние)
    assertThat(solution.getMergedConfiguration()).isNotSameAs(oldMerged);

    // и: маркеры решения покрывают новый подпроект (файл конфигурации и объект)
    assertThat(solution.getSourceState().isCurrent(ext3ConfigFile)).isTrue();
    var ext3ObjectFile = ext3Dir.resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo");
    assertThat(solution.getSourceState().isCurrent(ext3ObjectFile)).isTrue();
  }

  @Test
  void updateDiscardsDeletedExtensionSubproject(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1; подпроект расширения Расширение2 удалён с диска
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var oldMerged = solution.getMergedConfiguration();
    var ext2 = findExtension(solution, "Расширение2");
    var ext2ConfigFile = root.resolve("Расширение2").resolve("src")
      .resolve("Configuration").resolve("Configuration.mdo");

    PathUtils.deleteDirectory(root.resolve("Расширение2"));

    // when
    var report = solution.update();

    // then: перечитывание состава исключило расширение; отчёт — изменение состава
    // (ссылка самого расширения), контейнер-кандидат на обновление не попадал
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(ext2.getMdoReference(), UpdateReport.Kind.DELETED));

    // и: расширения в составе нет
    assertThat(solution.getExtensions()).hasSize(1);
    assertThat(solution.getExtensions()).doesNotContain(ext2);

    // и: его объекты и изменения исчезли из объединённой конфигурации
    var merged = solution.getMergedConfiguration();
    assertThat(merged).isNotSameAs(oldMerged);
    assertThat(merged.findChild(MdoReference.create(MDOType.DATA_PROCESSOR, "Расш2_Обработка1"))).isEmpty();
    assertThat(merged.findChild(MdoReference.create(MDOType.ROLE, "Расш2_ОсновнаяРоль"))).isEmpty();
    // Справочник2 — объект базы: модификация расширением исчезла
    var spr2Ref = MdoReference.create(MDOType.CATALOG, "Справочник2");
    var provenance = solution.getProvenance(spr2Ref);
    assertThat(provenance).isNotNull();
    assertThat(provenance.getOwnerRef()).isEqualTo(solution.getBaseConfiguration().getMdoReference());
    assertThat(provenance.getModifiedByExtensionRefs()).isEmpty();

    // и: маркер исчезнувшего файла конфигурации расширения удалён из SourceState
    assertThat(solution.getSourceState().getMarkers()).doesNotContainKey(ext2ConfigFile);
  }

  @Test
  void updateWithoutChangesReturnsEmptyReportAndKeepsModel(@TempDir Path tempDir) throws IOException {
    // given
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var oldMerged = solution.getMergedConfiguration();
    var oldExtensions = solution.getExtensions();
    var oldSourceState = solution.getSourceState();

    // when
    var report = solution.update();

    // then: пустой отчёт, модель не мутируется (подмены полей не произошло)
    assertThat(report.isEmpty()).isTrue();
    assertThat(solution.getMergedConfiguration()).isSameAs(oldMerged);
    assertThat(solution.getExtensions()).isSameAs(oldExtensions);
    assertThat(solution.getSourceState()).isSameAs(oldSourceState);
  }

  @Test
  void updateOnEmptySolutionReportsErrorWithoutMutations() {
    // when: update() и update(paths) на пустышке (EMPTY)
    var report = Solution.EMPTY.update();
    var reportPaths = Solution.EMPTY.update(List.of());

    // then: отчёт с ошибкой, изменений нет; EMPTY не мутирован
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(reportPaths.hasErrors()).isTrue();
    assertThat(reportPaths.getChanges()).isEmpty();
    assertThat(Solution.EMPTY.getMergedConfiguration()).isSameAs(Configuration.EMPTY);
    assertThat(Solution.EMPTY.getExtensions()).isEmpty();
    assertThat(Solution.EMPTY.getSourceState()).isNull();
  }

  @Test
  void updateWithoutSourceStateReportsError() {
    // given: решение без метаданных чтения (sourceState отсутствует)
    var solution = Solution.builder()
      .mergedConfiguration(Configuration.EMPTY)
      .build();

    // when
    var report = solution.update();

    // then: отчёт с ошибкой
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
  }

  @Test
  void updateWithExplicitPathsRoutesByContainerRoots(@TempDir Path tempDir) throws IOException {
    // given: явный список: объект расширения Расширение1 (мутация) и файл конфигурации
    // расширения Расширение2 (touch) — оба пути маршрутизируются своим контейнерам
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);

    var objectFile = root.resolve("Расширение1").resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<descriptionLength>25</descriptionLength>", "<descriptionLength>125</descriptionLength>"));
    var ext2ConfigFile = root.resolve("Расширение2").resolve("src")
      .resolve("Configuration").resolve("Configuration.mdo");
    Files.writeString(ext2ConfigFile, Files.readString(ext2ConfigFile));

    // when
    var report = solution.update(List.of(objectFile, ext2ConfigFile));

    // then: отчёт — изменения обоих контейнеров. Порядок изменений между контейнерами
    // не детерминирован: он следует за порядком списка extensions, который фиксируется
    // при чтении решения (порядок обхода дерева файлов)
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactlyInAnyOrder(
      new UpdateReport.Change(CATALOG3_REF, UpdateReport.Kind.RELOADED),
      new UpdateReport.Change(findExtension(solution, "Расширение2").getMdoReference(),
        UpdateReport.Kind.RELOADED));

    // и: данные мутации применены в объединённой конфигурации
    var freshCatalog = findCatalog(solution.getMergedConfiguration(), "Расш1_Справочник3");
    assertThat(freshCatalog.getDescriptionLength()).isEqualTo(125);
  }

  @Test
  void updateWithOutsideRootPathReportsErrorWithoutMutations(@TempDir Path tempDir) throws IOException {
    // given: путь вне корня решения
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var oldMerged = solution.getMergedConfiguration();
    var oldExtensions = solution.getExtensions();
    var outside = tempDir.resolve("outside").resolve("Configuration.mdo");

    // when
    var report = solution.update(List.of(outside));

    // then: ошибка в отчёте, подмена полей не происходит (атомарность замены)
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(solution.getMergedConfiguration()).isSameAs(oldMerged);
    assertThat(solution.getExtensions()).isSameAs(oldExtensions);
  }

  private static Path copySol1(Path tempDir) throws IOException {
    var root = tempDir.resolve("sol1");
    PathUtils.copyDirectory(SOL1_FIXTURE, root);
    return root;
  }

  private static Catalog findCatalog(Configuration cf, String name) {
    return cf.getCatalogs().stream()
      .filter(catalog -> name.equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }

  private static ConfigurationExtension findExtension(Solution solution, String name) {
    return solution.getExtensions().stream()
      .filter(ext -> name.equals(ext.getName()))
      .findFirst()
      .orElseThrow();
  }
}
