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
import com.github._1c_syntax.bsl.mdo.Enum;
import com.github._1c_syntax.bsl.mdo.MD;
import com.github._1c_syntax.bsl.types.ConfigurationSource;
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
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Фаза delta в {@link UpdateEngine}.
 * <p>
 * Дельта — чистая функция входов (старые дети контейнера, свежий порядок,
 * карта перечитанных объектов): (a) изменённый объект → {@code RELOADED} с новым
 * экземпляром на своей позиции нового порядка (старый экземпляр не считается
 * удалённым); (b) неизменённый → тот же экземпляр ({@code isSameAs}), позиция из
 * свежего порядка; (c) новый объект (файл в копии + запись в составе) →
 * {@code CREATED}, экземпляр прочитан; (d) исчезнувший (удалён из копии и из
 * состава) → {@code DELETED}; (e) переименование → {@code DELETED}(старый) +
 * {@code CREATED}(новый) без перепривязки ссылок. Фаза не мутирует модель:
 * старые экземпляры и контейнер не меняются (подмена — фаза применения).
 * Мутации ФС — только на копиях designer-фикстура в {@code @TempDir}.
 */
class UpdateEngineDeltaTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");

  private static final String CATALOG_FULL_NAME = "Catalog.Справочник1";
  private static final String ENUM_FULL_NAME = "Enum.Перечисление1";
  private static final String NEW_ENUM_FULL_NAME = "Enum.Перечисление2";

  @Test
  void deltaReportsReloadedForMutatedObject(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии фикстура; мутация XML-копии объекта
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var childrenBefore = List.copyOf(configuration.getChildren());

    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));

    // when: перечитывание изменённого объекта → дельта (кейс (a))
    var reload = UpdateEngine.reload(root, Set.of(CATALOG_FULL_NAME), MDCReadSettings.DEFAULT);
    var freshOrder = CompositionReader.of(root).compositionFullNames();
    var delta = UpdateEngine.delta(
      configuration, freshOrder, reload.reloaded(), root, ConfigurationSource.DESIGNER, MDCReadSettings.DEFAULT);

    // then: RELOADED — новый экземпляр со свежими данными на своей позиции нового порядка;
    // старый экземпляр изменённого объекта не DELETED
    assertThat(reload.errors()).isEmpty();
    assertThat(delta.errors()).isEmpty();
    assertThat(delta.changes()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));
    var fresh = delta.freshObjects().get(CATALOG_FULL_NAME);
    assertThat(fresh).isNotSameAs(oldCatalog);
    assertThat(((Catalog) fresh).isHierarchical()).isTrue();
    assertThat(positionInFreshObjects(delta, CATALOG_FULL_NAME))
      .isEqualTo(freshOrder.indexOf(CATALOG_FULL_NAME));

    // и: фаза не мутирует модель — данные старого экземпляра не перезаписаны, контейнер не тронут
    assertThat(oldCatalog.isHierarchical()).isFalse();
    assertModelUntouched(configuration, childrenBefore);
  }

  @Test
  void deltaKeepsIdentityOfUnchangedObjectsInFreshOrder(@TempDir Path tempDir) throws IOException {
    // given: перечитываний нет — все объекты фикстуры неизменны
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var oldEnum = findEnum(configuration);
    var childrenBefore = List.copyOf(configuration.getChildren());
    var freshOrder = CompositionReader.of(root).compositionFullNames();

    // when: дельта с пустой картой перечитанных (кейс (b))
    var delta = UpdateEngine.delta(
      configuration, freshOrder, Map.of(), root, ConfigurationSource.DESIGNER, MDCReadSettings.DEFAULT);

    // then: никаких изменений; идентичность сохранена; порядок = порядок источника
    assertThat(delta.errors()).isEmpty();
    assertThat(delta.changes()).isEmpty();
    assertThat(delta.freshObjects().keySet()).containsExactlyElementsOf(freshOrder);
    assertThat(delta.freshObjects().get(CATALOG_FULL_NAME)).isSameAs(oldCatalog);
    assertThat(delta.freshObjects().get(ENUM_FULL_NAME)).isSameAs(oldEnum);

    // и: контейнер не тронут
    assertModelUntouched(configuration, childrenBefore);
  }

  @Test
  void deltaReportsCreatedForObjectAddedToSource(@TempDir Path tempDir) throws IOException {
    // given: файл объекта добавлен в копию и файл конфигурации обновлён
    // (кейс (c)):Enums/Перечисление2.xml + <Enum>Перечисление2</Enum>
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());

    var sourceEnum = Files.readString(root.resolve("Enums").resolve("Перечисление1.xml"));
    Files.writeString(root.resolve("Enums").resolve("Перечисление2.xml"),
      sourceEnum.replace("<Name>Перечисление1</Name>", "<Name>Перечисление2</Name>"));
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Enum>Перечисление1</Enum>", "<Enum>Перечисление1</Enum>\n\t\t\t<Enum>Перечисление2</Enum>"));

    var freshOrder = CompositionReader.of(root).compositionFullNames();
    assertThat(freshOrder).contains(NEW_ENUM_FULL_NAME);

    // when
    var delta = UpdateEngine.delta(
      configuration, freshOrder, Map.of(), root, ConfigurationSource.DESIGNER, MDCReadSettings.DEFAULT);

    // then: CREATED — экземпляр прочитан с диска, позиция — из источника
    assertThat(delta.errors()).isEmpty();
    assertThat(delta.changes()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.ENUM, "Перечисление2"), UpdateReport.Kind.CREATED));
    var created = delta.freshObjects().get(NEW_ENUM_FULL_NAME);
    assertThat(created).isNotNull();
    assertThat(created.getName()).isEqualTo("Перечисление2");
    assertThat(positionInFreshObjects(delta, NEW_ENUM_FULL_NAME))
      .isEqualTo(freshOrder.indexOf(NEW_ENUM_FULL_NAME));

    // и: модель не мутируется — новый объект ещё не в контейнере (подмена — фаза применения)
    assertModelUntouched(configuration, childrenBefore);
  }

  @Test
  void deltaReportsDeletedForObjectRemovedFromSource(@TempDir Path tempDir) throws IOException {
    // given: файл объекта удалён из копии и из состава (кейс (d))
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldEnum = findEnum(configuration);
    var childrenBefore = List.copyOf(configuration.getChildren());

    Files.delete(root.resolve("Enums").resolve("Перечисление1.xml"));
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Enum>Перечисление1</Enum>", ""));

    var freshOrder = CompositionReader.of(root).compositionFullNames();
    assertThat(freshOrder).doesNotContain(ENUM_FULL_NAME);

    // when
    var delta = UpdateEngine.delta(
      configuration, freshOrder, Map.of(), root, ConfigurationSource.DESIGNER, MDCReadSettings.DEFAULT);

    // then: DELETED со ссылкой старого экземпляра; в свежем порядке объекта нет
    assertThat(delta.errors()).isEmpty();
    assertThat(delta.changes()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.ENUM, "Перечисление1"), UpdateReport.Kind.DELETED));
    assertThat(delta.freshObjects()).doesNotContainKey(ENUM_FULL_NAME);

    // и: модель не мутируется — старый экземпляр всё ещё в контейнере (подмена — фаза применения)
    assertModelUntouched(configuration, childrenBefore);
    assertThat(configuration.getChildren())
      .anySatisfy(child -> assertThat(child).isSameAs(oldEnum));
  }

  @Test
  void deltaReportsRenameAsDeletedAndCreatedWithoutRebinding(@TempDir Path tempDir) throws IOException {
    // given: файл объекта переименован и файл конфигурации обновлён — старый fullName
    // исчез, новый появился (кейс (e))
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldEnum = findEnum(configuration);
    var childrenBefore = List.copyOf(configuration.getChildren());

    var oldFile = root.resolve("Enums").resolve("Перечисление1.xml");
    var newFile = root.resolve("Enums").resolve("Перечисление2.xml");
    Files.move(oldFile, newFile);
    Files.writeString(newFile, Files.readString(newFile)
      .replace("<Name>Перечисление1</Name>", "<Name>Перечисление2</Name>"));
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Enum>Перечисление1</Enum>", "<Enum>Перечисление2</Enum>"));

    var freshOrder = CompositionReader.of(root).compositionFullNames();
    assertThat(freshOrder).doesNotContain(ENUM_FULL_NAME).contains(NEW_ENUM_FULL_NAME);

    // when
    var delta = UpdateEngine.delta(
      configuration, freshOrder, Map.of(), root, ConfigurationSource.DESIGNER, MDCReadSettings.DEFAULT);

    // then: переименование = DELETED(старый) + CREATED(новый), больше изменений нет —
    // перепривязки ссылок зависимых объектов дельта не выполняет
    assertThat(delta.errors()).isEmpty();
    assertThat(delta.changes()).containsExactlyInAnyOrder(
      new UpdateReport.Change(MdoReference.create(MDOType.ENUM, "Перечисление1"), UpdateReport.Kind.DELETED),
      new UpdateReport.Change(MdoReference.create(MDOType.ENUM, "Перечисление2"), UpdateReport.Kind.CREATED));
    assertThat(delta.changes()).hasSize(2);
    assertThat(delta.freshObjects()).doesNotContainKey(ENUM_FULL_NAME);
    assertThat(delta.freshObjects().get(NEW_ENUM_FULL_NAME)).isNotNull().isNotSameAs(oldEnum);

    // и: модель не мутируется — старый экземпляр остаётся в контейнере
    assertModelUntouched(configuration, childrenBefore);
    assertThat(configuration.getChildren())
      .anySatisfy(child -> assertThat(child).isSameAs(oldEnum));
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

  private static Enum findEnum(Configuration configuration) {
    return configuration.getEnums().stream()
      .filter(anEnum -> "Перечисление1".equals(anEnum.getName()))
      .findFirst()
      .orElseThrow();
  }

  private static int positionInFreshObjects(UpdateEngine.DeltaResult delta, String fullName) {
    return new ArrayList<>(delta.freshObjects().keySet()).indexOf(fullName);
  }

  private static void assertModelUntouched(Configuration configuration, List<MD> childrenBefore) {
    assertThat(configuration.getChildren()).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      assertThat(configuration.getChildren().get(i)).isSameAs(childrenBefore.get(i));
    }
  }
}