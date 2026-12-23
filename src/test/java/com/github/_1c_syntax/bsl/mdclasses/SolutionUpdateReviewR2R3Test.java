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
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code Solution.update()} — исправления замечаний ревью (R2, PR #761).
 * <p>
 * Кейсы:
 * <ol>
 *   <li>удаление файла объекта расширения: контейнер сохраняет подвешенный
 *       маркер, решение наследует его — следующий update() повторяет попытку
 *       (R2 #5030349013);</li>
 *   <li>вложенные корни контейнеров: маркер файла принадлежит состоянию
 *       контейнера с самым глубоким корнем, а не первому попавшемуся
 *       (R2 #5030349020);</li>
 *   <li>чужой Configuration.xml в корне EDT-расширения: известный путь
 *       конфигурации не смещается на чужой файл, дублей нет, модель не
 *       мутируется (R2 #5030349032);</li>
 *   <li>прямое ext.update() перед solution.update(): решение перестраивает
 *       слияние и публикует маркеры, пропуск перечитывания компонента
 *       сохраняется (R2 #5030349046).</li>
 * </ol>
 * Мутации ФС — только на копиях EDT-фикстура sol1 в {@code @TempDir}.
 */
class SolutionUpdateReviewR2R3Test {

  private static final Path SOL1_FIXTURE = Path.of("src", "test", "resources", "solutions", "sol1");

  private static final MdoReference CATALOG3_REF = MdoReference.create(MDOType.CATALOG, "Расш1_Справочник3");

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

  private static Catalog findCatalog(Configuration cf, String name) {
    return cf.getCatalogs().stream()
      .filter(catalog -> name.equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }
}
