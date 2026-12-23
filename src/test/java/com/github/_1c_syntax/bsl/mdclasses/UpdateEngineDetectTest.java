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
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Фаза detect в {@link UpdateEngine}.
 * <p>
 * {@code detect(null, state)} — сверка маркеров mtime+size всех файлов;
 * {@code detect(paths)} — доверие списку вызывающей стороны,
 * крайние случаи: путь вне корня → Error; неизвестный путь → rescanRequired.
 * Мутации ФС — только на копиях designer-фикстура в {@code @TempDir}.
 */
class UpdateEngineDetectTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");

  @Test
  void detectNullWithMutatedObjectFilePutsPathInChanged(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");

    // when: мутация копии файла объекта — маркеры (mtime+size) расходятся с диском
    Files.writeString(objectFile, "x", StandardOpenOption.APPEND);

    // then: путь в changed, остальные поля результата спокойные
    var result = UpdateEngine.detect(null, state);
    assertThat(result.changedFiles()).contains(objectFile);
    assertThat(result.compositionChanged()).isFalse();
    assertThat(result.rescanRequired()).isFalse();
    assertThat(result.errors()).isEmpty();
  }

  @Test
  void detectNullOnUnchangedTreeReturnsEmptyResult(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);

    // when
    var result = UpdateEngine.detect(null, state);

    // then
    assertThat(result.changedFiles()).isEmpty();
    assertThat(result.compositionChanged()).isFalse();
    assertThat(result.rescanRequired()).isFalse();
    assertThat(result.errors()).isEmpty();
  }

  @Test
  void detectNullWithMutatedCompositionFileMarksCompositionChanged(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);
    var compositionFile = root.resolve("Configuration.xml");

    // when: мутация файла конфигурации в копии
    Files.writeString(compositionFile, "\n", StandardOpenOption.APPEND);

    // then
    var result = UpdateEngine.detect(null, state);
    assertThat(result.compositionChanged()).isTrue();
    assertThat(result.changedFiles()).contains(compositionFile);
    assertThat(result.rescanRequired()).isFalse();
    assertThat(result.errors()).isEmpty();
  }

  @Test
  void detectExplicitListWithOutsideRootPathReportsError(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);
    var outside = tempDir.resolve("outside.xml");

    // when: путь вне корня контейнера в доверенном списке
    var result = UpdateEngine.detect(List.of(outside), state);

    // then: Error в отчёте, объект не затрагивается (путь не попал в changed)
    assertThat(result.errors())
      .singleElement()
      .satisfies(error -> {
        assertThat(error.path()).isEqualTo(outside);
        assertThat(error.message()).contains("вне корня");
      });
    assertThat(result.changedFiles()).isEmpty();
    assertThat(result.compositionChanged()).isFalse();
    assertThat(result.rescanRequired()).isFalse();
  }

  @Test
  void detectExplicitListWithUnknownPathRequiresRescan(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);
    // новый файл, появившийся после снимка маркеров: внутри root, но НЕ в маппинге состава
    var unknown = root.resolve("Catalogs").resolve("НовыйФайл.xml");
    Files.writeString(unknown, "<НовыйФайл/>");

    // when
    var result = UpdateEngine.detect(List.of(unknown), state);

    // then: полное перечитывание дерева исходников; путь сохранён в changed —
    // владелец резолвится по свежему маппингу в фазе подготовки
    assertThat(result.rescanRequired()).isTrue();
    assertThat(result.changedFiles()).contains(unknown);
    assertThat(result.compositionChanged()).isFalse();
    assertThat(result.errors()).isEmpty();
  }

  @Test
  void detectNullWithMtimeOnlyChangePutsPathInChanged(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");

    // when: touch без изменения размера — mtime сдвинут в прошлое
    Files.setLastModifiedTime(objectFile,
      FileTime.fromMillis(state.markerOf(objectFile).mtime() - 60_000));

    // then: isCurrent сверяет mtime+size — расхождение mtime это изменение
    // (безопасное ложное срабатывание: объект будет перезагружен)
    var result = UpdateEngine.detect(null, state);
    assertThat(result.changedFiles()).contains(objectFile);
  }

  @Test
  void detectExplicitListTrustedWithoutMarkerCheck(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    // файл НЕ мутирован: список вызывающей стороны доверяется — без сверки маркеров;
    // путь с избыточным сегментом — detect нормализует его
    var viaRedundantSegment =
      Path.of(root.toString(), "Catalogs", "..", "Catalogs", "Справочник1.xml");

    // when
    var result = UpdateEngine.detect(List.of(viaRedundantSegment), state);

    // then
    assertThat(result.changedFiles()).contains(objectFile);
    assertThat(result.compositionChanged()).isFalse();
    assertThat(result.rescanRequired()).isFalse();
    assertThat(result.errors()).isEmpty();
  }

  private static Path copyDesignerFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("cf");
    PathUtils.copyDirectory(DESIGNER_CF_FIXTURE, root);
    return root;
  }
}