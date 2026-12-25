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

import com.github._1c_syntax.bsl.types.MdoReference;
import lombok.Builder;
import lombok.Value;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;

/**
 * Отчёт об обновлении модели: пообъектные изменения и ошибки чтения.
 * <p>
 * Отчёт — сигнал для инвалидации сателлитного состояния потребителя (его собственных
 * кэшей поверх модели), а не механизм применения: модель уже обновлена к моменту
 * возврата {@code update()}. Потребитель по отчёту перезапрашивает изменённые объекты
 * ({@code findChild(ref)}) и убирает удалённые из своих кэшей.
 * <p>
 * Переименование представлено как пара {@code DELETED}(старая ссылка) + {@code CREATED}
 * (новая ссылка): перепривязка ссылок зависимых объектов не выполняется.
 */
@Value
@Builder
public class UpdateReport {

  List<Change> changes;
  List<Error> errors;
  /**
   * Объединённое представление заменено целиком (обновление {@link Solution}):
   * изменения компонент могли изменить эффективную модель без изменения ссылок
   * (слияние расширений, provenance) — потребителю недостаточно перечитывать
   * объекты из {@code changes}, кэши всего объединённого представления
   * подлежат полной инвалидации
   */
  boolean mergedViewReplaced;

  /**
   * @return {@code true}, если отчёт полностью пуст: без изменений, без ошибок
   * и без замены объединённого представления. Признак замены — сигнал полной
   * инвалидации кэшей потребителя: он не должен считаться пустотой, иначе
   * вызывающая сторона, пропускающая пустые отчёты, потеряет сигнал
   */
  public boolean isEmpty() {
    return changes.isEmpty() && errors.isEmpty() && !mergedViewReplaced;
  }

  /**
   * @return {@code true}, если при обновлении произошли ошибки. Ошибка отдельного
   * объекта не влияет на остальные изменения (объект остаётся со старым экземпляром);
   * критическая ошибка подготовки (например, битый файл конфигурации) прерывает
   * обновление целиком — модель остаётся нетронутой
   */
  public boolean hasErrors() {
    return !errors.isEmpty();
  }

  public static UpdateReport of(List<Change> changes, List<Error> errors) {
    return UpdateReport.builder()
      .changes(List.copyOf(changes))
      .errors(List.copyOf(errors))
      .build();
  }

  public static UpdateReport empty() {
    return of(List.of(), List.of());
  }

  /**
   * Отчёт с признаком полной замены объединённого представления: изменения
   * компонент решения могли изменить эффективную модель без изменения ссылок —
   * потребитель инвалидирует кэши всех объектов объединённого представления
   */
  public static UpdateReport ofMergedViewReplaced(List<Change> changes, List<Error> errors) {
    return UpdateReport.builder()
      .changes(List.copyOf(changes))
      .errors(List.copyOf(errors))
      .mergedViewReplaced(true)
      .build();
  }

  /**
   * Вид изменения объекта метаданных
   */
  public enum Kind {
    /** Объект перечитан, в модели новый экземпляр на позиции старого */
    RELOADED,
    /** Объект появился в источниках */
    CREATED,
    /** Объект исчез из источников (включая старую половину переименования) */
    DELETED
  }

  /**
   * Изменение одного объекта метаданных.
   *
   * @param mdoReference ссылка на объект
   * @param kind вид изменения (CREATED/RELOADED/DELETED)
   */
  public record Change(MdoReference mdoReference, Kind kind) {
  }

  /**
   * Ошибка обновления: файл и/или объект + описание.
   * Критическая ошибка подготовки оставляет модель нетронутой.
   *
   * @param path файл, вызвавший ошибку; null — ошибка связана только с объектом
   * @param mdoReference объект, с которым связана ошибка; null — ссылка недоступна
   * @param message описание ошибки
   */
  public record Error(@Nullable Path path, @Nullable MdoReference mdoReference, String message) {
  }
}
