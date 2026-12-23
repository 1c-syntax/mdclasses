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
import com.github._1c_syntax.bsl.test_utils.Fixtures;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Managed-кэши {@link ExternalDataProcessor}: {@code allModules}, {@code storageFields},
 * {@code plainStorageFields}, {@code children}, {@code plainChildren}, {@code defaultFormMap}.
 * Геттеры возвращают кэшированные значения до {@code invalidateCaches()};
 * мутация входа ({@code modules}) — package-сеттером на свежепрочитанной копии фикстуры:
 * {@code getNoCache} не засоряет общий кэш {@link Fixtures}.
 */
class ExternalDataProcessorCacheTest {

  private static final String PACK = "external";
  private static final String MDO_REF = "ТестоваяВнешняяОбработка";

  private static ExternalDataProcessor freshProcessor() {
    return (ExternalDataProcessor) Fixtures.getNoCache(PACK, MDO_REF, false, MDCReadSettings.DEFAULT);
  }

  @Test
  void getAllModulesCacheInvalidatedByInvalidateCaches() {
    // given
    var epf = freshProcessor();

    // when: первое обращение вычисляет кэш
    var l1 = epf.getAllModules();
    assertThat(l1).isNotEmpty();

    // then: повторный вызов не пересчитывает — тот же экземпляр списка
    assertThat(epf.getAllModules()).isSameAs(l1);

    // when: мутация входа (modules) package-сеттером
    var extraModule = ObjectModule.builder()
      .uri(URI.create("bsl://external-data-processor-cache-test/extra.bsl"))
      .build();
    var mutatedModules = new ArrayList<>(epf.getModules());
    mutatedModules.add(extraModule);
    epf.setModules(mutatedModules);

    // then: без инвалидации кэш возвращает устаревшее значение
    assertThat(epf.getAllModules()).isSameAs(l1);

    // when: сброс managed-кэшей
    epf.invalidateCaches();

    // then: кэш пересчитан от нового входа — другой экземпляр с добавленным модулем
    var l2 = epf.getAllModules();
    assertThat(l2).isNotSameAs(l1);
    assertThat(l2).contains(extraModule);

    // и: повторный вызов кэширует новое значение
    assertThat(epf.getAllModules()).isSameAs(l2);
  }

  @Test
  void getStorageFieldsCacheRecomputedByInvalidateCaches() {
    var epf = freshProcessor();
    assertCacheRecomputed(epf, epf::getStorageFields);
  }

  @Test
  void getPlainStorageFieldsCacheRecomputedByInvalidateCaches() {
    var epf = freshProcessor();
    assertCacheRecomputed(epf, epf::getPlainStorageFields);
  }

  @Test
  void getChildrenCacheRecomputedByInvalidateCaches() {
    var epf = freshProcessor();
    assertCacheRecomputed(epf, epf::getChildren);
  }

  @Test
  void getPlainChildrenCacheRecomputedByInvalidateCaches() {
    var epf = freshProcessor();
    assertCacheRecomputed(epf, epf::getPlainChildren);
  }

  @Test
  void getDefaultFormMapCacheRecomputedByInvalidateCaches() {
    var epf = freshProcessor();
    assertCacheRecomputed(epf, epf::getDefaultFormMap);
  }

  /**
   * Универсальный сценарий кэша: значение кэшируется до {@code invalidateCaches()};
   * после сброса — новый экземпляр со значением, согласованным с предыдущим.
   */
  private static <T> void assertCacheRecomputed(ExternalDataProcessor epf, Supplier<T> getter) {
    // when: первое обращение вычисляет кэш
    var v1 = getter.get();
    assertThat(v1).isNotNull();

    // then: повторный вызов не пересчитывает — тот же экземпляр
    assertThat(getter.get()).isSameAs(v1);

    // when: сброс managed-кэшей
    epf.invalidateCaches();

    // then: пересчитано — новый экземпляр, значение согласовано с предыдущим
    var v2 = getter.get();
    assertThat(v2).isNotSameAs(v1);
    assertThat(v2).isEqualTo(v1);

    // и: повторный вызов кэширует новое значение
    assertThat(getter.get()).isSameAs(v2);
  }
}