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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SourceStateTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");

  @Test
  void captureCreatesMarkerForEveryFileInTree(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);

    // when
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);

    // then
    var normalizedRoot = root.toAbsolutePath().normalize();
    assertThat(state.getRoot()).isEqualTo(normalizedRoot);

    var expectedFiles = new HashSet<Path>();
    try (var paths = Files.walk(normalizedRoot)) {
      paths.filter(Files::isRegularFile)
        .forEach(path -> expectedFiles.add(path.toAbsolutePath().normalize()));
    }
    assertThat(expectedFiles).isNotEmpty();
    assertThat(state.getMarkers().keySet()).containsExactlyInAnyOrderElementsOf(expectedFiles);

    // значения маркера соответствуют live-атрибутам файла
    var objectFile = normalizedRoot.resolve("Catalogs").resolve("Справочник1.xml");
    var marker = state.markerOf(objectFile);
    assertThat(marker).isNotNull();
    assertThat(marker.size()).isEqualTo(Files.size(objectFile));
    assertThat(marker.mtime()).isEqualTo(Files.getLastModifiedTime(objectFile).toMillis());
  }

  @Test
  void isCurrentRightAfterCapture(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);

    // when / then
    assertThat(state.isCurrent(root.resolve("Catalogs").resolve("Справочник1.xml"))).isTrue();
  }

  @Test
  void isCurrentFalseAfterFileMutation(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");

    // when: изменение размера файла в копии
    Files.writeString(objectFile, "x", StandardOpenOption.APPEND);

    // then
    assertThat(state.isCurrent(objectFile)).isFalse();
  }

  @Test
  void ownerOfObjectFileReturnsItsReference(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);

    // when / then
    assertThat(state.ownerOf(root.resolve("Catalogs").resolve("Справочник1.xml")))
      .contains(MdoReference.create(MDOType.CATALOG, "Справочник1"));
  }

  @Test
  void ownerOfModuleInsideObjectDirReturnsNearestObjectAncestor(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);

    // when / then: Ext-модуль внутри папки объекта — ближайший предок-объект
    var moduleFile = root.resolve("Catalogs").resolve("Справочник1")
      .resolve("Ext").resolve("ManagerModule.bsl");
    assertThat(state.ownerOf(moduleFile))
      .contains(MdoReference.create(MDOType.CATALOG, "Справочник1"));
  }

  @Test
  void ownerOfEmptyForFilesOutsideObjects(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    // файл в папке группы, не являющейся объектом (создаётся в копии @TempDir до снимка маркеров)
    var foreignFile = root.resolve("Catalogs").resolve("ЧужойФайл.xml");
    Files.writeString(foreignFile, "<ЧужойФайл/>");
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);

    // when / then
    // файл в папке группы, но не объект и не внутри объекта
    assertThat(state.ownerOf(foreignFile)).isEmpty();
    // файл конфигурации в корне ни к одному объекту не относится
    assertThat(state.ownerOf(root.resolve("Configuration.xml"))).isEmpty();
  }

  @Test
  void replaceMarkersUpdatesGivenFilesAndPreservesRest(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    var otherFile = root.resolve("Documents").resolve("Документ1.xml");
    // мутация двух файлов в копии
    Files.writeString(objectFile, "x", StandardOpenOption.APPEND);
    Files.writeString(otherFile, "y", StandardOpenOption.APPEND);
    assertThat(state.isCurrent(objectFile)).isFalse();
    assertThat(state.isCurrent(otherFile)).isFalse();

    // when: обновляем маркер только у объекта
    var updated = state.replaceMarkers(List.of(objectFile));

    // then: маркер объекта обновлён
    assertThat(updated.isCurrent(objectFile)).isTrue();
    // остальные поля сохранены
    assertThat(updated.getRoot()).isEqualTo(state.getRoot());
    assertThat(updated.getReadSettings()).isEqualTo(state.getReadSettings());
    assertThat(updated.getFileOwners()).isEqualTo(state.getFileOwners());
    assertThat(updated.markerOf(otherFile)).isEqualTo(state.markerOf(otherFile));
    // другой файл остаётся «изменённым»
    assertThat(updated.isCurrent(otherFile)).isFalse();
  }

  @Test
  void withMarkersAndOwnersReplacesBothMapsAndPreservesRest(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var state = SourceState.capture(root, MDCReadSettings.DEFAULT);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    var otherFile = root.resolve("Documents").resolve("Документ1.xml");
    var documentRef = MdoReference.create(MDOType.DOCUMENT, "Документ1");

    // when: новые карта маркеров и карта «файл → владелец»
    var updated = state.withMarkersAndOwners(
      Map.of(objectFile, new SourceState.FileMarker(1L, 2L)),
      Map.of(otherFile, documentRef));

    // then: обе карты заменены, остальные поля сохранены
    assertThat(updated.getMarkers()).containsOnlyKeys(objectFile);
    assertThat(updated.markerOf(objectFile)).isEqualTo(new SourceState.FileMarker(1L, 2L));
    assertThat(updated.ownerOf(otherFile)).contains(documentRef);
    assertThat(updated.ownerOf(objectFile)).isEmpty();
    assertThat(updated.getRoot()).isEqualTo(state.getRoot());
    assertThat(updated.getReadSettings()).isEqualTo(state.getReadSettings());
    assertThat(updated.getConfigurationSource()).isEqualTo(state.getConfigurationSource());
  }

  private static Path copyDesignerFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("cf");
    PathUtils.copyDirectory(DESIGNER_CF_FIXTURE, root);
    return root;
  }
}