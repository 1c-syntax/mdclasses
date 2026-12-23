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

import com.github._1c_syntax.bsl.mdo.children.ObjectModule;
import com.github._1c_syntax.bsl.reader.MDOReader;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Managed-кэши {@link ExternalReport}.
 * Геттеры возвращают кэшированные значения до {@code invalidateCaches()};
 * мутация входа ({@code modules}) — package-сеттером на копии designer-фикстура в {@code @TempDir}.
 */
class ExternalReportCacheTest {

  private static final Path DESIGNER_ERF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "external", "src", "erf");

  @Test
  void getAllModulesCacheInvalidatedByInvalidateCaches(@TempDir Path tempDir) throws IOException {
    // given
    var root = tempDir.resolve("erf");
    PathUtils.copyDirectory(DESIGNER_ERF_FIXTURE, root);
    var report = (ExternalReport) MDOReader.readExternalSource(root.resolve("ТестовыйВнешнийОтчет.xml"));

    // when: первое обращение вычисляет кэш
    var l1 = report.getAllModules();

    // then: повторный вызов не пересчитывает — тот же экземпляр списка
    assertThat(report.getAllModules()).isSameAs(l1);

    // when: мутация входа (modules) package-сеттером
    var extraModule = ObjectModule.builder()
      .uri(URI.create("bsl://external-report-cache-test/extra.bsl"))
      .build();
    var mutatedModules = new ArrayList<>(report.getModules());
    mutatedModules.add(extraModule);
    report.setModules(mutatedModules);

    // then: без инвалидации кэш возвращает устаревшее значение
    assertThat(report.getAllModules()).isSameAs(l1);

    // when: сброс managed-кэшей контейнера
    report.invalidateCaches();

    // then: кэш пересчитан от нового входа — другой экземпляр с добавленным модулем
    var l2 = report.getAllModules();
    assertThat(l2).isNotSameAs(l1);
    assertThat(l2).contains(extraModule);

    // и: повторный вызов кэширует новое значение
    assertThat(report.getAllModules()).isSameAs(l2);
  }

  @Test
  void allCacheGettersReturnFreshValuesAfterInvalidateCaches(@TempDir Path tempDir) throws IOException {
    // given
    var root = tempDir.resolve("erf");
    PathUtils.copyDirectory(DESIGNER_ERF_FIXTURE, root);
    var report = (ExternalReport) MDOReader.readExternalSource(root.resolve("ТестовыйВнешнийОтчет.xml"));

    // when: первое обращение вычисляет все кэши
    var modules1 = report.getAllModules();
    var storageFields1 = report.getStorageFields();
    var plainStorageFields1 = report.getPlainStorageFields();
    var children1 = report.getChildren();
    var plainChildren1 = report.getPlainChildren();
    var defaultFormMap1 = report.getDefaultFormMap();

    // then: повторные вызовы не пересчитывают — те же экземпляры
    assertThat(report.getAllModules()).isSameAs(modules1);
    assertThat(report.getStorageFields()).isSameAs(storageFields1);
    assertThat(report.getPlainStorageFields()).isSameAs(plainStorageFields1);
    assertThat(report.getChildren()).isSameAs(children1);
    assertThat(report.getPlainChildren()).isSameAs(plainChildren1);
    assertThat(report.getDefaultFormMap()).isSameAs(defaultFormMap1);

    // и: значения консистентны с фикстурой
    assertThat(modules1).hasSize(2);
    assertThat(storageFields1).isNotEmpty();
    assertThat(plainStorageFields1).isNotEmpty();
    assertThat(children1).hasSize(8);
    assertThat(plainChildren1).hasSize(10);
    assertThat(defaultFormMap1).hasSize(6);

    // when: сброс managed-кэшей контейнера
    report.invalidateCaches();

    // then: геттеры возвращают новые экземпляры с тем же составом (вход не менялся)
    var modules2 = report.getAllModules();
    assertThat(modules2).isNotSameAs(modules1).isEqualTo(modules1);
    var storageFields2 = report.getStorageFields();
    assertThat(storageFields2).isNotSameAs(storageFields1).isEqualTo(storageFields1);
    var plainStorageFields2 = report.getPlainStorageFields();
    assertThat(plainStorageFields2).isNotSameAs(plainStorageFields1).isEqualTo(plainStorageFields1);
    var children2 = report.getChildren();
    assertThat(children2).isNotSameAs(children1).isEqualTo(children1);
    var plainChildren2 = report.getPlainChildren();
    assertThat(plainChildren2).isNotSameAs(plainChildren1).isEqualTo(plainChildren1);
    var defaultFormMap2 = report.getDefaultFormMap();
    assertThat(defaultFormMap2).isNotSameAs(defaultFormMap1).isEqualTo(defaultFormMap1);

    // и: повторные вызовы кэшируют новые значения
    assertThat(report.getAllModules()).isSameAs(modules2);
    assertThat(report.getStorageFields()).isSameAs(storageFields2);
    assertThat(report.getPlainStorageFields()).isSameAs(plainStorageFields2);
    assertThat(report.getChildren()).isSameAs(children2);
    assertThat(report.getPlainChildren()).isSameAs(plainChildren2);
    assertThat(report.getDefaultFormMap()).isSameAs(defaultFormMap2);
  }

  @Test
  void cacheGettersWorkOnEmptyReport() {
    // given
    var report = ExternalReport.builder().build();

    // when/then: геттеры работают на пустом отчете и не бросают
    assertThat(report.getAllModules()).isEmpty();
    assertThat(report.getStorageFields()).isEmpty();
    assertThat(report.getPlainStorageFields()).isEmpty();
    assertThat(report.getChildren()).isEmpty();
    assertThat(report.getPlainChildren()).isEmpty();
    assertThat(report.getDefaultFormMap()).hasSize(6);

    // when: сброс managed-кэшей контейнера
    report.invalidateCaches();

    // then: геттеры продолжают работать, значения консистентны
    assertThat(report.getAllModules()).isEmpty();
    assertThat(report.getStorageFields()).isEmpty();
    assertThat(report.getPlainStorageFields()).isEmpty();
    assertThat(report.getChildren()).isEmpty();
    assertThat(report.getPlainChildren()).isEmpty();
    assertThat(report.getDefaultFormMap()).hasSize(6);
  }
}