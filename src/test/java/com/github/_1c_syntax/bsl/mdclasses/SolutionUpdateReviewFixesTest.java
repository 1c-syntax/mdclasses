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
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@code Solution.update()} — замечания ревью механизма обновления решения.
 * <p>
 * Кейсы: (1) файл, добавленный в дерево существующего объекта расширения после
 * чтения решения, обнаруживается обходом дерева — владелец перечитывается
 * (замечание #2); (2) контейнер, не вошедший в явный список обновления,
 * сохраняет подвешенный маркер: снимок уровня решения не публикует маркер
 * для неперечитанных данных, следующий автоматический update() обнаруживает
 * отложенное изменение (замечание #6); (3) отчёт обновления решения несёт
 * признак полной замены объединённого представления (A2); (4) неполный обход
 * дерева (доступ к каталогу запрещён) не подтверждает отсутствие членства —
 * известное расширение не исключается из состава (A3).
 * Мутации ФС — только на копиях EDT-фикстура sol1 в {@code @TempDir}.
 */
class SolutionUpdateReviewFixesTest {

  private static final Path SOL1_FIXTURE = Path.of("src", "test", "resources", "solutions", "sol1");

  private static final MdoReference CATALOG3_REF = MdoReference.create(MDOType.CATALOG, "Расш1_Справочник3");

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
  void updateKeepsExtensionHiddenByIncompleteScan(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1; доступ к каталогу Расширение2 запрещён —
    // обход дерева состава неполон и файл конфигурации расширения не виден
    assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var extensionsBefore = List.copyOf(solution.getExtensions());
    var ext2Dir = root.resolve("Расширение2");
    var ext2ConfigFile = ext2Dir.resolve("src").resolve("Configuration").resolve("Configuration.mdo");

    Files.setPosixFilePermissions(ext2Dir, PosixFilePermissions.fromString("---------"));
    try {
      // кейс осмыслен только при фактически запрещённом доступе
      // (запуск от root запрет не создаёт)
      assumeTrue(!Files.isReadable(ext2ConfigFile));

      // when
      var report = solution.update();

      // then: неполный обход не подтверждает отсутствие членства — расширение
      // остаётся в составе, исключение (DELETED) не публикуется
      assertThat(solution.getExtensions()).containsExactlyElementsOf(extensionsBefore);
      assertThat(report.getChanges()).isEmpty();

      // и: недоступный файл конфигурации — честная ошибка обновления контейнера
      assertThat(report.getErrors()).singleElement().satisfies(error ->
        assertThat(error.path()).isEqualTo(ext2ConfigFile));
    } finally {
      Files.setPosixFilePermissions(ext2Dir, PosixFilePermissions.fromString("rwx------"));
    }
  }

  private static Path copySol1(Path tempDir) throws IOException {
    var root = tempDir.resolve("sol1");
    PathUtils.copyDirectory(SOL1_FIXTURE, root);
    return root;
  }

  private static ConfigurationExtension findExtension(Solution solution, String name) {
    return solution.getExtensions().stream()
      .filter(ext -> name.equals(ext.getName()))
      .findFirst()
      .orElseThrow();
  }
}
