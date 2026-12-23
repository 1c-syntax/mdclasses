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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code Solution.update()} — исправления замечаний ревью (R4, PR #761).
 * <p>
 * Кейсы:
 * <ol>
 *   <li>булк-импорт маркеров при обновлении решения: маркер файла берётся
 *       только из самого глубокого состояния контейнера, покрывающего файл;
 *       если у самого глубокого состояния маркера нет, файл в снимок решения
 *       не попадает — маркер неглубокого корня не наследуется
 *       (R4 #5035401309);</li>
 *   <li>индекс членства строится независимо от доступности базового
 *       состояния: расширение с отказанным baseline не пересоздаётся из
 *       собственного файла конфигурации при каждом update()
 *       (R4 arch, minor).</li>
 * </ol>
 * Мутации ФС — только на копиях фикстур в {@code @TempDir}.
 */
class SolutionUpdateReviewR4Test {

  private static final Path SOL1_FIXTURE = Path.of("src", "test", "resources", "solutions", "sol1");

  private static final Path EXT1_FIXTURE =
    Path.of("src", "test", "resources", "solutions", "sol1", "Расширение1");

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

  private static Path copySol1(Path tempDir) throws IOException {
    var root = tempDir.resolve("sol1");
    PathUtils.copyDirectory(SOL1_FIXTURE, root);
    return root;
  }
}