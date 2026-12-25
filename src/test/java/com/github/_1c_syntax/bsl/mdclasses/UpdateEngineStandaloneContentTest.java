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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Файлы состава автономного контента как файлы контейнера в {@link UpdateEngine}:
 * Designer {@code Ext/StandaloneConfigurationContent.bin} и EDT
 * {@code src/Configuration/MobileApplicationContent.scc} не имеют владельца
 * в маппинге состава — данные обновляются только перечитыванием контейнера,
 * и только до публикации маркера файла.
 * Кейсы: (1) Designer — изменение файла состава (период выгрузки) приводит
 * к перечитыванию контейнера: состав автономного контента свежий, маркер
 * файла продвинут; (2) EDT — то же для MobileApplicationContent.scc.
 * Мутации ФС — только на копиях фикстур в {@code @TempDir}.
 */
class UpdateEngineStandaloneContentTest {

  private static final Path DESIGNER_5_1_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses_5_1", "src", "cf");

  private static final Path EDT_5_1_CONFIGURATION_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "mdclasses_5_1", "configuration");

  @Test
  void updateRefreshesStandaloneContentOnDesignerContentFileChange(@TempDir Path tempDir) throws IOException {
    // given: Designer-конфигурация с файлом состава автономного контента
    // (Ext/StandaloneConfigurationContent.bin): у файла нет владельца
    // в маппинге состава, данные обновляются только перечитыванием контейнера
    var root = tempDir.resolve("cf");
    PathUtils.copyDirectory(DESIGNER_5_1_CF_FIXTURE, root);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    assertThat(configuration.getStandaloneContent().getUsedItems()).isNotEmpty();
    assertThat(configuration.getStandaloneContent().getExchangePeriod()).isEqualTo(300);

    // when: файл состава автономного контента изменён (период выгрузки)
    var contentFile = root.resolve("Ext").resolve("StandaloneConfigurationContent.bin");
    Files.writeString(contentFile, Files.readString(contentFile)
      .replace("<ExchangePeriod>300</ExchangePeriod>", "<ExchangePeriod>600</ExchangePeriod>"));
    var report = configuration.update();

    // then: контейнер перечитан, состав автономного контента свежий,
    // маркер файла продвинут (данные обновлены ДО публикации маркера)
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(configuration.getMdoReference(), UpdateReport.Kind.RELOADED));
    assertThat(configuration.getStandaloneContent().getExchangePeriod()).isEqualTo(600);
    assertThat(configuration.getSourceState().isCurrent(contentFile)).isTrue();
  }

  @Test
  void updateRefreshesStandaloneContentOnEdtContentFileChange(@TempDir Path tempDir) throws IOException {
    // given: EDT-конфигурация с файлом состава мобильного приложения
    // (src/Configuration/MobileApplicationContent.scc)
    var root = tempDir.resolve("configuration");
    PathUtils.copyDirectory(EDT_5_1_CONFIGURATION_FIXTURE, root);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    assertThat(configuration.getStandaloneContent().getUsedItems()).isNotEmpty();
    assertThat(configuration.getStandaloneContent().getExchangePeriod()).isEqualTo(300);

    // when: файл состава изменён
    var contentFile = root.resolve("src").resolve("Configuration").resolve("MobileApplicationContent.scc");
    Files.writeString(contentFile, Files.readString(contentFile)
      .replace("exchangePeriod=\"300\"", "exchangePeriod=\"600\""));
    var report = configuration.update();

    // then: контейнер перечитан, состав свежий, маркер продвинут
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(configuration.getMdoReference(), UpdateReport.Kind.RELOADED));
    assertThat(configuration.getStandaloneContent().getExchangePeriod()).isEqualTo(600);
    assertThat(configuration.getSourceState().isCurrent(contentFile)).isTrue();
  }
}
