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
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Managed-кэш {@code allModules} в {@link Configuration}.
 * Геттер возвращает кэшированный список до {@code invalidateCaches()};
 * мутация входа ({@code modules}) — package-сеттером на копии designer-фикстура в {@code @TempDir}.
 */
class ConfigurationCacheTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");

  @Test
  void getAllModulesCacheInvalidatedByInvalidateCaches(@TempDir Path tempDir) throws IOException {
    // given
    var root = tempDir.resolve("cf");
    PathUtils.copyDirectory(DESIGNER_CF_FIXTURE, root);
    var config = (Configuration) MDClasses.createConfiguration(root);

    // when: первое обращение вычисляет кэш
    var l1 = config.getAllModules();

    // then: повторный вызов не пересчитывает — тот же экземпляр списка
    assertThat(config.getAllModules()).isSameAs(l1);

    // when: мутация входа (modules) package-сеттером
    var extraModule = ObjectModule.builder()
      .uri(URI.create("bsl://configuration-cache-test/extra.bsl"))
      .build();
    var mutatedModules = new ArrayList<>(config.getModules());
    mutatedModules.add(extraModule);
    config.setModules(mutatedModules);

    // then: без инвалидации кэш возвращает устаревшее значение
    assertThat(config.getAllModules()).isSameAs(l1);

    // when: сброс managed-кэшей контейнера
    config.invalidateCaches();

    // then: кэш пересчитан от нового входа — другой экземпляр с добавленным модулем
    var l2 = config.getAllModules();
    assertThat(l2).isNotSameAs(l1);
    assertThat(l2).contains(extraModule);

    // и: повторный вызов кэширует новое значение
    assertThat(config.getAllModules()).isSameAs(l2);
  }
}
