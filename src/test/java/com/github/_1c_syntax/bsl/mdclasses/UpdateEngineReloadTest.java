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
import com.github._1c_syntax.bsl.types.ScriptVariant;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Фаза reload в {@link UpdateEngine}.
 * <p>
 * Перечитывание изменённого объекта даёт новый экземпляр со свежими данными
 * (после мутации XML-копии); битый XML и отсутствие объекта в папке
 * ({@code MDOReader.read} возвращает {@code null}) — Error в списке ошибок,
 * без исключения наружу. Фаза подготовки не мутирует модель: старые экземпляры
 * и контейнер не меняются. Мутации ФС — только на копиях designer-фикстура
 * в {@code @TempDir}.
 */
class UpdateEngineReloadTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");

  private static final String CATALOG_FULL_NAME = "Catalog.Справочник1";
  private static final String ENUM_FULL_NAME = "Enum.Перечисление1";

  @Test
  void reloadOfMutatedObjectReturnsNewInstanceWithFreshData(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии фикстура; старый экземпляр объекта
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var fullName = oldCatalog.getMdoRef(ScriptVariant.ENGLISH);
    assertThat(fullName).isEqualTo(CATALOG_FULL_NAME);
    assertThat(oldCatalog.isHierarchical()).isFalse();

    // when: мутация XML-копии объекта — Hierarchical false → true
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));

    // then: новый экземпляр со свежими данными, не старый
    var result = UpdateEngine.reload(root, Set.of(fullName), MDCReadSettings.DEFAULT);
    assertThat(result.errors()).isEmpty();
    assertThat(result.reloaded()).containsOnlyKeys(fullName);
    var fresh = result.reloaded().get(fullName);
    assertThat(fresh).isInstanceOf(Catalog.class).isNotSameAs(oldCatalog);
    assertThat(((Catalog) fresh).isHierarchical()).isTrue();

    // и: старый экземпляр не тронут (данные перечитывания не мутируют модель)
    assertThat(oldCatalog.isHierarchical()).isFalse();
  }

  @Test
  void reloadWithBrokenXmlReportsErrorWithoutThrowing(@TempDir Path tempDir) throws IOException {
    // given: копия файла объекта испорчена в невалидный XML (незакрытые теги)
    var root = copyDesignerFixture(tempDir);
    var brokenFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(brokenFile, "<MetaDataObject>\n\t<Catalog>\n\t\t<Name>Справочник1</Name>");

    // when: reload двух fullName — битый и целый; исключение наружу не бросается
    var result = UpdateEngine.reload(root, Set.of(CATALOG_FULL_NAME, ENUM_FULL_NAME), MDCReadSettings.DEFAULT);

    // then: Error по битому объекту (ссылка на объект + сообщение); путь файла null —
    // на входе fullName, путь недоступен (согласно сигнатуре reload)
    assertThat(result.errors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isNull();
      assertThat(error.mdoReference()).isEqualTo(MdoReference.create(MDOType.CATALOG, "Справочник1"));
      assertThat(error.message()).contains("Не удалось перечитать объект", CATALOG_FULL_NAME);
    });

    // и: остальные fullName перечитываются нормально
    assertThat(result.reloaded()).containsOnlyKeys(ENUM_FULL_NAME);
    assertThat(result.reloaded().get(ENUM_FULL_NAME)).isNotNull();
  }

  @Test
  void reloadWithUnknownFullNameReportsError(@TempDir Path tempDir) throws IOException {
    // given: объекта нет на диске — MDOReader.read вернёт null
    var root = copyDesignerFixture(tempDir);
    var unknown = "Catalog.Несуществующий";

    // when
    var result = UpdateEngine.reload(root, Set.of(unknown), MDCReadSettings.DEFAULT);

    // then: null трактуется как ошибка; в карте экземпляров ничего нет
    assertThat(result.reloaded()).isEmpty();
    assertThat(result.errors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isNull();
      assertThat(error.mdoReference()).isEqualTo(MdoReference.create(MDOType.CATALOG, "Несуществующий"));
      assertThat(error.message()).contains(unknown);
    });
  }

  @Test
  void reloadDoesNotMutateModel(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var childrenBefore = List.copyOf(configuration.getChildren());

    // when: мутация XML-копии объекта и его перечитывание
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));
    var result = UpdateEngine.reload(root, Set.of(oldCatalog.getMdoRef(ScriptVariant.ENGLISH)),
      MDCReadSettings.DEFAULT);

    // then: контейнер отдаёт те же экземпляры в том же порядке (подмена — фаза применения)
    assertThat(result.errors()).isEmpty();
    assertThat(configuration.getChildren()).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      assertThat(configuration.getChildren().get(i)).isSameAs(childrenBefore.get(i));
    }

    // и: данные старого экземпляра не перезаписаны свежими
    assertThat(oldCatalog.isHierarchical()).isFalse();
  }

  private static Path copyDesignerFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("cf");
    PathUtils.copyDirectory(DESIGNER_CF_FIXTURE, root);
    return root;
  }

  private static Catalog findCatalog(Configuration configuration) {
    return configuration.getCatalogs().stream()
      .filter(catalog -> "Справочник1".equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }
}