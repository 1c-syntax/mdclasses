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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
 * полей не происходит (атомарность замены); (8) файл, добавленный в объект
 * расширения после чтения решения, обнаруживается обходом дерева — владелец
 * объекта перечитывается; (9) контейнер, не вошедший в явный список обновления,
 * сохраняет подвешенный маркер: снимок уровня решения не публикует маркер
 * для неперечитанных данных, следующий автоматический update() обнаруживает
 * отложенное изменение; (10) обновление с изменениями компонент — отчёт несёт
 * признак полной замены объединённого представления (подмена полей);
 * (11) неполный обход дерева не подтверждает отсутствие членства — известное
 * расширение не исключается из состава (результат обхода передаётся методу напрямую);
 * (12) удаление файла объекта расширения: контейнер сохраняет подвешенный
 * маркер, решение наследует его — следующий update() повторяет попытку;
 * (13) вложенные корни контейнеров: маркер файла принадлежит состоянию
 * контейнера с самым глубоким корнем, а не первому попавшемуся;
 * (14) чужой Configuration.xml в корне EDT-расширения: известный путь
 * конфигурации не смещается на чужой файл, дублей нет, модель не мутируется;
 * (15) прямое ext.update() перед solution.update(): решение перестраивает
 * слияние и публикует маркеры, пропуск перечитывания компонента сохраняется;
 * (16) булк-импорт маркеров: маркер файла берётся только из состояния контейнера
 * с самым глубоким корнем — маркер неглубокого корня не наследуется;
 * (17) индекс членства не зависит от доступности базового состояния:
 * расширение с отказанным baseline не пересоздаётся из собственного файла
 * конфигурации при каждом update(); (18) расширение, обнаруженное при
 * update() без базового состояния, дописывается в индекс членства
 * аддитивно — следующее обновление не пересоздаёт его, исчезновение
 * подпроекта распознаётся.
 * Мутации ФС — только на копиях EDT-фикстур (sol1, Расширение1) в {@code @TempDir}.
 */
class SolutionUpdateTest {

  private static final Path SOL1_FIXTURE = Path.of("src", "test", "resources", "solutions", "sol1");

  private static final Path EXT1_FIXTURE =
    Path.of("src", "test", "resources", "solutions", "sol1", "Расширение1");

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

  @Test
  void updateDetectsFileAddedToExtensionObject(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1; к существующему каталогу расширения добавлен
    // ObjectModule.bsl — ни один захваченный файл не изменился, у нового файла
    // нет маркера
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var catalogDir = root.resolve("Расширение1").resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3");
    var moduleFile = catalogDir.resolve("ObjectModule.bsl");
    Files.writeString(moduleFile, "// Объектный модуль\n");

    // when
    var report = solution.update();

    // then: новый файл обнаружен обходом дерева — владелец объекта перечитан
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(CATALOG3_REF, UpdateReport.Kind.RELOADED));

    // и: данные применены — маркер нового файла опубликован на уровне решения
    // и контейнера
    assertThat(solution.getSourceState().isCurrent(moduleFile)).isTrue();
    var ext1 = findExtension(solution, "Расширение1");
    assertThat(ext1.getSourceState().isCurrent(moduleFile)).isTrue();
  }

  @Test
  void updateKeepsPendingMarkerForContainerNotExplicitlyUpdated(@TempDir Path tempDir) throws IOException {
    // given: объект расширения Расширение1 изменён и заголовок конфигурации
    // расширения Расширение2 изменён на диске
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var objectFile = root.resolve("Расширение1").resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<descriptionLength>25</descriptionLength>", "<descriptionLength>125</descriptionLength>"));
    var ext2ConfigFile = root.resolve("Расширение2").resolve("src")
      .resolve("Configuration").resolve("Configuration.mdo");
    Files.writeString(ext2ConfigFile, Files.readString(ext2ConfigFile)
      .replace("<value>Расширение2</value>", "<value>Расширение2 обновлён</value>"));

    // when: явно обновлён только объект Расширение1
    var firstReport = solution.update(List.of(objectFile));
    assertThat(firstReport.hasErrors()).isFalse();
    assertThat(firstReport.getChanges()).containsExactly(
      new UpdateReport.Change(CATALOG3_REF, UpdateReport.Kind.RELOADED));

    // then: Расширение2 не перечитывался — маркер его файла конфигурации
    // подвешен (снимок уровня решения не публикует маркер неперечитанных данных)
    assertThat(solution.getSourceState().isCurrent(ext2ConfigFile)).isFalse();

    // when: автоматическое обновление
    var secondReport = solution.update();

    // then: отложенное изменение обнаружено — заголовок Расширение2 перечитан
    assertThat(secondReport.hasErrors()).isFalse();
    assertThat(secondReport.getChanges()).containsExactly(
      new UpdateReport.Change(findExtension(solution, "Расширение2").getMdoReference(),
        UpdateReport.Kind.RELOADED));
  }

  @Test
  void updateSignalsFullMergedViewReplacement(@TempDir Path tempDir) throws IOException {
    // given
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var objectFile = root.resolve("Расширение1").resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<descriptionLength>25</descriptionLength>", "<descriptionLength>125</descriptionLength>"));

    // when: обновление с изменениями компонент — объединённое представление
    // заменено целиком (повторное слияние, подмена полей)
    var report = solution.update();

    // then: отчёт несёт признак полной замены — потребитель инвалидирует
    // кэши всего объединённого представления, а не только перечисленные ссылки
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.isMergedViewReplaced()).isTrue();

    // и: обновление без изменений — ранний выход, подмены полей нет, признак не установлен
    var emptyReport = solution.update();
    assertThat(emptyReport.isEmpty()).isTrue();
    assertThat(emptyReport.isMergedViewReplaced()).isFalse();
  }

  @Test
  void incompleteScanDoesNotConfirmExtensionAbsence(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1 (Конфигурация, Расширение1, Расширение2).
    // Файл конфигурации Расширение2 не входит в найденные файлы: в реальной
    // файловой системе так происходит при отказе доступа к каталогу, и обход
    // дерева оказывается неполон. Результат обхода передаётся методу напрямую —
    // сценарий воспроизводим на любой ОС без изменения прав доступа
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var extensionsBefore = List.copyOf(solution.getExtensions());
    var ext2 = findExtension(solution, "Расширение2");
    var trackedFiles = List.of(
      root.resolve("Конфигурация").resolve("src").resolve("Configuration").resolve("Configuration.mdo"),
      root.resolve("Расширение1").resolve("src").resolve("Configuration").resolve("Configuration.mdo"));
    var errors = new ArrayList<UpdateReport.Error>();

    // when: обход неполон — отсутствие файла не подтверждается
    var partial = solution.reReadExtensions(new MDClasses.FindFilesResult(trackedFiles, false), errors);

    // then: известное расширение сохранено, исключение (DELETED) не опубликовано
    assertThat(partial.extensions()).containsExactlyElementsOf(extensionsBefore);
    assertThat(partial.changes()).isEmpty();
    assertThat(errors).isEmpty();

    // и: полный обход с тем же списком файлов подтверждает отсутствие —
    // расширение исключается из состава изменением DELETED
    var complete = solution.reReadExtensions(new MDClasses.FindFilesResult(trackedFiles, true), errors);
    assertThat(complete.extensions()).containsExactlyElementsOf(
      extensionsBefore.stream().filter(ext -> ext != ext2).toList());
    assertThat(complete.changes()).containsExactly(
      new UpdateReport.Change(ext2.getMdoReference(), UpdateReport.Kind.DELETED));
  }

  @Test
  void updateRetriesDeletedObjectFileWithPendingMarker(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1; файл объекта расширения удалён с диска —
    // объект остаётся в составе расширения (файл конфигурации цел), поэтому
    // контейнер сохраняет подвешенный маркер файла и повторяет попытку чтения
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var objectFile = root.resolve("Расширение1").resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo");
    Files.delete(objectFile);

    // when: первое обновление — контейнер перечитывание удалённого файла не завершает
    var firstReport = solution.update();

    // then: ошибка перечитывания честно сообщена, изменений модели нет
    assertThat(firstReport.hasErrors()).isTrue();
    assertThat(firstReport.getChanges()).isEmpty();

    // и: решение наследует подвешенный маркер контейнера — файл не «забыт»
    var ext1 = findExtension(solution, "Расширение1");
    assertThat(solution.getSourceState().markerOf(objectFile)).isNotNull();
    assertThat(solution.getSourceState().markerOf(objectFile))
      .isEqualTo(ext1.getSourceState().markerOf(objectFile));

    // when: второе обновление — попытка повторяется (маркер обнаружен как устаревший)
    var secondReport = solution.update();

    // then: перечитывание удалённого файла повторено — ошибка сообщена снова
    assertThat(secondReport.hasErrors()).isTrue();
  }

  @Test
  void updateNestedRootMarkerBelongsToDeepestContainerState(@TempDir Path tempDir) throws IOException {
    // given: вложенное расширение — корень внутри корня базы: копия
    // Расширение1 (uuid и имя файла конфигурации исправлены; имена дочерних
    // объектов сохранены — новое расширение модифицирует те же объекты)
    var root = copySol1(tempDir);
    var ext3Dir = root.resolve("Конфигурация").resolve("Расширение3");
    PathUtils.copyDirectory(root.resolve("Расширение1"), ext3Dir);
    var ext3ConfigFile = ext3Dir.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
    Files.writeString(ext3ConfigFile, Files.readString(ext3ConfigFile)
      .replace("49b29d30-70f0-4b31-a6b9-5058e55510f2", UUID.randomUUID().toString())
      .replace("<name>Расширение1</name>", "<name>Расширение3</name>")
      .replace("<value>Расширение1</value>", "<value>Расширение3</value>"));
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var nestedFile = ext3Dir.resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo");

    // when: файл объекта вложенного расширения испорчен на диске; решение
    // обновляется: база перечитывается (свои файлы целы), вложенное расширение
    // тоже — но перечитывание его объекта завершается ошибкой
    Files.writeString(nestedFile, "<сломанный>xml</сломанный>");
    var report = solution.update();

    // then: ошибка перечитывания вложенного расширения сообщена
    assertThat(report.hasErrors()).isTrue();

    // и: файл принадлежит вложенному расширению, а не базе: корень базы
    // покрывает вложенный корень, но маркер должен быть у состояния
    // контейнера с самым глубоким корнем — база не должна продвигать
    // маркер чужого файла (подвешенное состояние сохраняется)
    assertThat(solution.getSourceState().isCurrent(nestedFile)).isFalse();
    var ext3 = findExtension(solution, "Расширение3");
    assertThat(solution.getSourceState().markerOf(nestedFile))
      .isEqualTo(ext3.getSourceState().markerOf(nestedFile));
  }

  @Test
  void updateIgnoresForeignConfigurationXmlInExtensionRoot(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1; после чтения в корне EDT-расширения
    // появляется чужой Configuration.xml (формат Конфигуратора): live-детект
    // отдаёт ему предпочтение, известный путь конфигурации расширения
    // не должен смещаться на чужой файл
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var foreignXml = root.resolve("Расширение1").resolve("Configuration.xml");
    Files.writeString(foreignXml, "мусор вместо 1С-конфигурации");
    var markersBefore = Map.copyOf(solution.getSourceState().getMarkers());

    // when: решение обновляется
    var report = solution.update();

    // then: дублей нет: расширение не пересоздано из .mdo-кандидата, чужой
    // файл не прочитан как контейнер
    assertThat(solution.getExtensions()).hasSize(2);
    assertThat(solution.getExtensions())
      .extracting(ConfigurationExtension::getName)
      .containsExactlyInAnyOrder("Расширение1", "Расширение2");
    // и: ошибка честно сообщена, изменений нет
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    // и: маркеры не замусорены: чужой файл маркера не получает
    assertThat(solution.getSourceState().getMarkers()).isEqualTo(markersBefore);
  }

  @Test
  void updateRebuildsMergeAfterDirectExtensionUpdate(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1; объект расширения изменён на диске
    // (25 → 125: меняются и mtime, и размер файла)
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var objectFile = root.resolve("Расширение1").resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<descriptionLength>25</descriptionLength>", "<descriptionLength>125</descriptionLength>"));
    var ext1 = findExtension(solution, "Расширение1");

    // when: расширение обновлено напрямую через getExtensions(): данные
    // применены, маркер файла свеж в состоянии контейнера
    var extReport = ext1.update();

    // then: компонент сообщил изменение сам
    assertThat(extReport.hasErrors()).isFalse();
    assertThat(extReport.getChanges()).containsExactly(
      new UpdateReport.Change(CATALOG3_REF, UpdateReport.Kind.RELOADED));

    // when: решение обновляется — изменение уже применено компонентом,
    // update() видит только свежий маркер файла (пути отсеиваются)
    var report = solution.update();

    // then: компоненты не перечитывались — новых изменений в отчёте этого
    // update() нет, но слияние перестроено: данные компонента дошли до
    // объединённого представления, признак полной замены установлен
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.isMergedViewReplaced()).isTrue();
    var freshCatalog = findCatalog(solution.getMergedConfiguration(), "Расш1_Справочник3");
    assertThat(freshCatalog.getDescriptionLength()).isEqualTo(125);

    // и: маркеры решения опубликованы: файл актуален на уровне решения
    assertThat(solution.getSourceState().isCurrent(objectFile)).isTrue();

    // when: повторное обновление без изменений на диске
    var repeatReport = solution.update();

    // then: ранний выход: пустой отчёт, подмены полей нет
    assertThat(repeatReport.isEmpty()).isTrue();
    assertThat(repeatReport.isMergedViewReplaced()).isFalse();
  }

  @Test
  void updateDoesNotInheritShallowMarkerWhenDeepestStateLacksIt(@TempDir Path tempDir) throws IOException {
    // given: вложенное расширение — корень внутри корня базы (копия sol1 +
    // Расширение3 под Конфигурацией; uuid и имя файла конфигурации исправлены).
    // Дескриптор объекта удалён до чтения: расширение объявляет его в составе,
    // но файла нет — состояние вложенного расширения маркера файла не имеет
    var root = copySol1(tempDir);
    var ext3Dir = root.resolve("Конфигурация").resolve("Расширение3");
    PathUtils.copyDirectory(root.resolve("Расширение1"), ext3Dir);
    var ext3ConfigFile = ext3Dir.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
    Files.writeString(ext3ConfigFile, Files.readString(ext3ConfigFile)
      .replace("49b29d30-70f0-4b31-a6b9-5058e55510f2", UUID.randomUUID().toString())
      .replace("<name>Расширение1</name>", "<name>Расширение3</name>")
      .replace("<value>Расширение1</value>", "<value>Расширение3</value>"));
    var nestedFile = ext3Dir.resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo");
    Files.delete(nestedFile);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);

    // when: дескриптор объекта вложенного расширения пересоздан испорченным —
    // база файл «видит» (объекта в составе базы нет), вложенное расширение
    // его перечитывание завершается ошибкой
    Files.writeString(nestedFile, "<сломанный>xml</сломанный>");
    var report = solution.update();

    // then: ошибка перечитывания честно сообщена
    assertThat(report.hasErrors()).isTrue();

    // и: маркер файла не унаследован от базы — состояние вложенного
    // расширения (самый глубокий корень) маркера файла не имеет, и маркер
    // базы не должен протекать в снимок решения: иначе файл считается
    // текущим, и следующий update() не маршрутизирует его расширению
    assertThat(solution.getSourceState().markerOf(nestedFile)).isNull();
    assertThat(solution.getSourceState().isCurrent(nestedFile)).isFalse();

    // when: второе обновление — попытка повторяется
    var secondReport = solution.update();

    // then: ошибка перечитывания сообщена снова — файл не «забыт»
    assertThat(secondReport.hasErrors()).isTrue();
  }

  @Test
  void updateKeepsMembershipOfExtensionWithRejectedBaseline(@TempDir Path tempDir) throws IOException {
    // given: решение из единственного EDT-расширения под корнем «Конфигуратора»:
    // в корне лежит Configuration.xml (определение формата — по факту наличия;
    // сам файл не читается: обход исключает его по имени родительского каталога
    // «Ext»), поэтому источник дескриптора расширения (EDT) не совпадает
    // с источником корня (DESIGNER) — базовое состояние чтения не фиксируется
    var root = tempDir.resolve("sol");
    Files.createDirectories(root);
    var extDir = root.resolve("Ext");
    PathUtils.copyDirectory(EXT1_FIXTURE, extDir);
    Files.writeString(extDir.resolve("Configuration.xml"), "мусор вместо 1С-конфигурации");
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);

    // предусловие: базовое состояние расширения не зафиксировано —
    // членство нельзя построить из SourceState контейнера
    var ext = solution.getExtensions().getFirst();
    assertThat(ext.getName()).isEqualTo("Расширение1");
    assertThat(ext.getSourceState()).isNull();

    // when: решение обновляется — собственный файл конфигурации расширения
    // должен быть распознан как известный
    var report = solution.update();

    // then: членство сохранено: расширение не пересоздано из собственного
    // файла конфигурации, дублей нет, изменений состава нет
    assertThat(solution.getExtensions()).hasSize(1);
    assertThat(report.getChanges()).isEmpty();

    // и: второе обновление — список не растёт
    var repeatReport = solution.update();
    assertThat(solution.getExtensions()).hasSize(1);
    assertThat(repeatReport.getChanges()).isEmpty();
  }

  @Test
  void updateKeepsMembershipOfExtensionDiscoveredWithoutBaseline(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1; затем в дерево добавлен смешанный по формату
    // подпроект: EDT-расширение под «Ext» (копия Расширение1, uuid и имя
    // исправлены) + мусорный Configuration.xml в корне расширения (обход
    // исключает его по имени родительского каталога «Ext») — источник
    // дескриптора (EDT) не совпадает с источником корня (DESIGNER), базовое
    // состояние расширения, прочитанного при обновлении, не фиксируется
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    assertThat(solution.getExtensions()).hasSize(2);

    var extDir = root.resolve("Ext");
    PathUtils.copyDirectory(EXT1_FIXTURE, extDir);
    var extConfigFile = extDir.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
    Files.writeString(extConfigFile, Files.readString(extConfigFile)
      .replace("49b29d30-70f0-4b31-a6b9-5058e55510f2", UUID.randomUUID().toString())
      .replace("<name>Расширение1</name>", "<name>Расширение4</name>")
      .replace("<value>Расширение1</value>", "<value>Расширение4</value>"));
    Files.writeString(extDir.resolve("Configuration.xml"), "мусор вместо 1С-конфигурации");

    // when: первое обновление — расширение обнаруживается перечитыванием состава
    var report = solution.update();

    // then: расширение добавлено в состав, отчёт — изменение состава
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).contains(
      new UpdateReport.Change(MdoReference.create(MDOType.CONFIGURATION, "Расширение4"),
        UpdateReport.Kind.CREATED));
    var ext4 = findExtension(solution, "Расширение4");
    // предусловие: базовое состояние расширения не зафиксировано — членство
    // нельзя построить из SourceState контейнера, только из индекса
    assertThat(ext4.getSourceState()).isNull();

    // when: второе обновление — на диске не изменилось ни одного файла
    var repeatReport = solution.update();

    // then: членство сохранено через индекс: расширение не пересоздано из
    // собственного файла конфигурации, дублей нет, отчёт пуст
    assertThat(repeatReport.hasErrors()).isFalse();
    assertThat(repeatReport.getChanges()).isEmpty();
    assertThat(solution.getExtensions()).hasSize(3);
    assertThat(findExtension(solution, "Расширение4")).isSameAs(ext4);

    // when: подпроект удалён с диска
    PathUtils.deleteDirectory(extDir);
    var deleteReport = solution.update();

    // then: исчезновение распознано через индекс: расширение исключено из
    // состава, отчёт — DELETED
    assertThat(deleteReport.hasErrors()).isFalse();
    assertThat(deleteReport.getChanges()).contains(
      new UpdateReport.Change(MdoReference.create(MDOType.CONFIGURATION, "Расширение4"),
        UpdateReport.Kind.DELETED));
    assertThat(solution.getExtensions()).hasSize(2);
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
