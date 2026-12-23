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

import com.github._1c_syntax.bsl.mdo.CommonModule;
import com.github._1c_syntax.bsl.mdo.CommonTemplate;
import com.github._1c_syntax.bsl.mdo.children.ObjectModule;
import com.github._1c_syntax.bsl.types.MdoReference;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Managed-кэш {@link ConfigurationExtension}.
 * Геттеры возвращают кэшированные значения до {@code invalidateCaches()};
 * мутация входа ({@code modules}) — package-сеттером на расширении, собранном билдером.
 */
class ConfigurationExtensionCacheTest {

  @Test
  void getAllModulesCacheInvalidatedByInvalidateCaches() {
    // given
    var baseModule = ObjectModule.builder()
      .uri(URI.create("bsl://configuration-extension-cache-test/base.bsl"))
      .build();
    var ext = ConfigurationExtension.builder()
      .modules(List.of(baseModule))
      .build();

    // when: первое обращение вычисляет кэш
    var l1 = ext.getAllModules();

    // then: повторный вызов не пересчитывает — тот же экземпляр списка
    assertThat(ext.getAllModules()).isSameAs(l1);

    // when: мутация входа (modules) package-сеттером
    var extraModule = ObjectModule.builder()
      .uri(URI.create("bsl://configuration-extension-cache-test/extra.bsl"))
      .build();
    var mutatedModules = new ArrayList<>(ext.getModules());
    mutatedModules.add(extraModule);
    ext.setModules(mutatedModules);

    // then: без инвалидации кэш возвращает устаревшее значение
    assertThat(ext.getAllModules()).isSameAs(l1);

    // when: сброс managed-кэшей контейнера
    ext.invalidateCaches();

    // then: кэш пересчитан от нового входа — другой экземпляр с добавленным модулем
    var l2 = ext.getAllModules();
    assertThat(l2).isNotSameAs(l1);
    assertThat(l2).contains(extraModule);

    // и: повторный вызов кэширует новое значение
    assertThat(ext.getAllModules()).isSameAs(l2);
  }

  @Test
  void otherCachesInvalidatedByInvalidateCaches() {
    // given: расширение с данными — compute-методы LazyLoader строят новые коллекции
    var module = ObjectModule.builder()
      .uri(URI.create("bsl://configuration-extension-cache-test/data.bsl"))
      .build();
    var commonModule = CommonModule.builder()
      .name("ОбщийМодуль")
      .uri(URI.create("bsl://configuration-extension-cache-test/common.bsl"))
      .mdoReference(MdoReference.create("CommonModule.ОбщийМодуль"))
      .build();
    var child = CommonTemplate.builder()
      .name("Макет")
      .mdoReference(MdoReference.create("CommonTemplate.Макет"))
      .build();
    var ext = ConfigurationExtension.builder()
      .modules(List.of(module))
      .commonModules(List.of(commonModule))
      .children(List.of(child))
      .build();

    // when: вычислены все кэши
    var allModules = ext.getAllModules();
    var plainChildren = ext.getPlainChildren();
    var modulesByType = ext.getModulesByType();
    var modulesByURI = ext.getModulesByURI();
    var modulesByObject = ext.getModulesByObject();
    var commonModulesByName = ext.getCommonModulesByName();
    var indexesByMdoRef = ext.getIndexesByMdoRef();
    var childrenByMdoRef = ext.getChildrenByMdoRef();

    // then: повторные вызовы возвращают те же экземпляры — кэш удерживается
    assertThat(ext.getAllModules()).isSameAs(allModules);
    assertThat(ext.getPlainChildren()).isSameAs(plainChildren);
    assertThat(ext.getModulesByType()).isSameAs(modulesByType);
    assertThat(ext.getModulesByURI()).isSameAs(modulesByURI);
    assertThat(ext.getModulesByObject()).isSameAs(modulesByObject);
    assertThat(ext.getCommonModulesByName()).isSameAs(commonModulesByName);
    assertThat(ext.getIndexesByMdoRef()).isSameAs(indexesByMdoRef);
    assertThat(ext.getChildrenByMdoRef()).isSameAs(childrenByMdoRef);

    // when: сброс managed-кэшей контейнера
    ext.invalidateCaches();

    // then: геттеры возвращают новые экземпляры — кэши пересчитаны
    assertThat(ext.getAllModules()).isNotSameAs(allModules);
    assertThat(ext.getPlainChildren()).isNotSameAs(plainChildren);
    assertThat(ext.getModulesByType()).isNotSameAs(modulesByType);
    assertThat(ext.getModulesByURI()).isNotSameAs(modulesByURI);
    assertThat(ext.getModulesByObject()).isNotSameAs(modulesByObject);
    assertThat(ext.getCommonModulesByName()).isNotSameAs(commonModulesByName);
    assertThat(ext.getIndexesByMdoRef()).isNotSameAs(indexesByMdoRef);
    assertThat(ext.getChildrenByMdoRef()).isNotSameAs(childrenByMdoRef);

    // и: пересчитанные значения корректны
    assertThat(ext.getAllModules()).contains(module);
    assertThat(ext.getPlainChildren()).contains(child);
    assertThat(ext.getModulesByType()).containsEntry(module.getUri(), module.getModuleType());
    assertThat(ext.getModulesByURI()).containsEntry(module.getUri(), module);
    assertThat(ext.getModulesByObject()).containsEntry(module.getUri(), ext);
    assertThat(ext.getCommonModulesByName()).containsKey("ОбщийМодуль");
    assertThat(ext.getIndexesByMdoRef()).isEmpty();
    assertThat(ext.getChildrenByMdoRef()).containsKey(child.getMdoReference());
  }
}