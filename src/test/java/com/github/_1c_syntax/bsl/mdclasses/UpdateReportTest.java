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
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class UpdateReportTest {

  @Test
  void emptyReport() {
    var report = UpdateReport.empty();

    assertThat(report.isEmpty()).isTrue();
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors()).isEmpty();
  }

  @Test
  void reportWithChangesAndErrors() {
    var reloaded = MdoReference.create(MDOType.CATALOG, "Справочник1");
    var created = MdoReference.create(MDOType.DOCUMENT, "Документ1");
    var deleted = MdoReference.create(MDOType.CHART_OF_ACCOUNTS, "ПланСчетов1");

    var changes = List.of(
      new UpdateReport.Change(reloaded, UpdateReport.Kind.RELOADED),
      new UpdateReport.Change(created, UpdateReport.Kind.CREATED),
      new UpdateReport.Change(deleted, UpdateReport.Kind.DELETED)
    );
    var error = new UpdateReport.Error(Path.of("Configuration.xml"), reloaded, "битый XML");

    var report = UpdateReport.of(changes, List.of(error));

    assertThat(report.isEmpty()).isFalse();
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).containsExactlyElementsOf(changes);
    assertThat(report.getErrors()).containsExactly(error);
  }

  @Test
  void reportWithOnlyChangesHasNoErrors() {
    var change = new UpdateReport.Change(
      MdoReference.create(MDOType.CATALOG, "Справочник1"),
      UpdateReport.Kind.RELOADED
    );

    var report = UpdateReport.of(List.of(change), List.of());

    assertThat(report.isEmpty()).isFalse();
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(change);
  }

  @Test
  void reportWithOnlyErrors() {
    var error = new UpdateReport.Error(null, null, "ошибка чтения");

    var report = UpdateReport.of(List.of(), List.of(error));

    assertThat(report.isEmpty()).isFalse();
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).containsExactly(error);
  }

  @Test
  void mergedViewReplacedMakesReportNonEmpty() {
    var report = UpdateReport.ofMergedViewReplaced(List.of(), List.of());

    // сигнал полной инвалидации кэшей объединённого представления
    // не должен теряться за пустотой изменений и ошибок
    assertThat(report.isEmpty()).isFalse();
    assertThat(report.isMergedViewReplaced()).isTrue();
  }

  @Test
  void listsAreImmutable() {
    var report = UpdateReport.of(
      List.of(new UpdateReport.Change(
        MdoReference.create(MDOType.CATALOG, "Справочник1"),
        UpdateReport.Kind.RELOADED
      )),
      List.of(new UpdateReport.Error(null, null, "ошибка"))
    );

    var changes = report.getChanges();
    var errors = report.getErrors();
    assertThatExceptionOfType(UnsupportedOperationException.class)
      .isThrownBy(() -> changes.add(null));
    assertThatExceptionOfType(UnsupportedOperationException.class)
      .isThrownBy(() -> changes.remove(0));
    var firstChange = changes.get(0);
    assertThatExceptionOfType(UnsupportedOperationException.class)
      .isThrownBy(() -> changes.set(0, firstChange));

    assertThatExceptionOfType(UnsupportedOperationException.class)
      .isThrownBy(() -> errors.add(null));
    assertThatExceptionOfType(UnsupportedOperationException.class)
      .isThrownBy(() -> errors.remove(0));
    var firstError = errors.get(0);
    assertThatExceptionOfType(UnsupportedOperationException.class)
      .isThrownBy(() -> errors.set(0, firstError));
  }
}