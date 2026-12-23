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
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code Solution.update()} — исправления замечаний ревью (R2, PR #761).
 * <p>
 * Кейсы: (1) удаление файла объекта расширения: контейнер сохраняет подвешенный
 * маркер, решение наследует его — следующий update() повторяет попытку
 * (R2 #5030349013).
 * Мутации ФС — только на копиях EDT-фикстура sol1 в {@code @TempDir}.
 */
class SolutionUpdateReviewR2R3Test {

  private static final Path SOL1_FIXTURE = Path.of("src", "test", "resources", "solutions", "sol1");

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
