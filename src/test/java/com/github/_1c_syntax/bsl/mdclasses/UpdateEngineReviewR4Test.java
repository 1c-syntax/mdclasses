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

import com.github._1c_syntax.bsl.mdo.Language;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Кейсы замечаний ревью R4 для {@link UpdateEngine} (встроенные языки EDT).
 * <p>
 * R4 #5035401323: новый встроенный язык EDT (узел {@code <languages>} в файле
 * конфигурации) отдельного дескриптора не имеет: дельта-фаза пробовала
 * standalone-чтение, которое завершалось ошибкой — обновление репортало
 * «Не удалось прочитать новый объект», а язык исчезал из модели; forceUpdate()
 * той же standalone-дорогой язык не восстанавливал. Данные нового встроенного
 * языка берутся из свежего чтения контейнера: язык репортится CREATED,
 * неизменённые языки сохраняют идентичность; standalone-чтение языков для
 * форматов с отдельными дескрипторами (Конфигуратор) сохранено.
 * Мутации ФС — только на копиях фикстура в {@code @TempDir}.
 */
class UpdateEngineReviewR4Test {

  private static final Path EXT_FIXTURE =
    Path.of("src", "test", "resources", "solutions", "sol1", "Расширение1");

  private static final MdoReference LANGUAGE_REF = MdoReference.create(MDOType.LANGUAGE, "Русский");
  private static final MdoReference GERMAN_LANGUAGE_REF = MdoReference.create(MDOType.LANGUAGE, "Немецкий");

  /**
   * Узел нового встроенного языка: добавляется в копию файла конфигурации
   * по образцу существующего узла {@code <languages>}
   */
  private static final String GERMAN_LANGUAGE_NODE = """
      <languages uuid="a1000000-0000-4000-8000-000000000001">
        <name>Немецкий</name>
        <objectBelonging>Adopted</objectBelonging>
        <languageCode>de</languageCode>
      </languages>
      """;

  @Test
  void updateCreatesNewInlineEdtLanguageFromFreshContainer(@TempDir Path tempDir) throws IOException {
    // given: EDT-расширение; новый встроенный язык добавлен в файл конфигурации
    // после чтения модели (в модели только Русский)
    var root = copyExtensionFixture(tempDir);
    var ext = (ConfigurationExtension) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldLanguage = (Language) ext.findChild(LANGUAGE_REF).orElseThrow();
    assertThat(ext.findChild(GERMAN_LANGUAGE_REF)).isEmpty();

    // when: в файл конфигурации дописан узел <languages>
    var compositionFile = compositionFile(root);
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("  </languages>\n", "  </languages>\n  " + GERMAN_LANGUAGE_NODE));
    var report = ext.update();

    // then: ошибок нет; новый язык в модели со свежими данными, репорт CREATED;
    // неизменённый язык сохраняет идентичность
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(ext.getMdoReference(), UpdateReport.Kind.RELOADED),
      new UpdateReport.Change(GERMAN_LANGUAGE_REF, UpdateReport.Kind.CREATED));
    var freshLanguage = (Language) ext.findChild(GERMAN_LANGUAGE_REF).orElseThrow();
    assertThat(freshLanguage.getLanguageCode()).isEqualTo("de");
    assertThat(ext.findChild(LANGUAGE_REF)).containsSame(oldLanguage);
    assertThat(ext.getSourceState().isCurrent(compositionFile)).isTrue();
  }

  @Test
  void forceUpdateCreatesNewInlineEdtLanguage(@TempDir Path tempDir) throws IOException {
    // given: новый встроенный язык добавлен в файл конфигурации после чтения модели
    var root = copyExtensionFixture(tempDir);
    var ext = (ConfigurationExtension) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldLanguage = (Language) ext.findChild(LANGUAGE_REF).orElseThrow();
    var compositionFile = compositionFile(root);
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("  </languages>\n", "  </languages>\n  " + GERMAN_LANGUAGE_NODE));

    // when: принудительное обновление (весь каталог считается изменённым)
    var report = ext.forceUpdate();

    // then: новый язык восстановлен из данных свежего контейнера, репорт CREATED
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).anySatisfy(change -> {
      assertThat(change.mdoReference()).isEqualTo(GERMAN_LANGUAGE_REF);
      assertThat(change.kind()).isEqualTo(UpdateReport.Kind.CREATED);
    });
    var freshLanguage = (Language) ext.findChild(GERMAN_LANGUAGE_REF).orElseThrow();
    assertThat(freshLanguage.getLanguageCode()).isEqualTo("de");
    assertThat(ext.findChild(LANGUAGE_REF)).containsSame(oldLanguage);
  }

  @Test
  void updateWithObjectPathOnlyCreatesNewInlineEdtLanguage(@TempDir Path tempDir) throws IOException {
    // given: новый встроенный язык добавлен в файл конфигурации после чтения
    // модели; в явном списке обновления — только файл объекта (путь файла
    // конфигурации в список не вошёл — compositionChanged остаётся ложным)
    var root = copyExtensionFixture(tempDir);
    var ext = (ConfigurationExtension) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var compositionFile = compositionFile(root);
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("  </languages>\n", "  </languages>\n  " + GERMAN_LANGUAGE_NODE));
    var objectFile = root.resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo");

    // when: обновление с явным списком без пути файла конфигурации
    var report = ext.update(List.of(objectFile));

    // then: отложенный язык не потерян молча: выполненное свежего чтение
    // контейнера (заголовок перечитан), язык репорт CREATED, маркер файла
    // конфигурации опубликован
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).anySatisfy(change -> {
      assertThat(change.mdoReference()).isEqualTo(GERMAN_LANGUAGE_REF);
      assertThat(change.kind()).isEqualTo(UpdateReport.Kind.CREATED);
    });
    var freshLanguage = (Language) ext.findChild(GERMAN_LANGUAGE_REF).orElseThrow();
    assertThat(freshLanguage.getLanguageCode()).isEqualTo("de");
    assertThat(ext.getSourceState().isCurrent(compositionFile)).isTrue();
  }

  private static Path copyExtensionFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("ext");
    PathUtils.copyDirectory(EXT_FIXTURE, root);
    return root;
  }

  private static Path compositionFile(Path root) {
    return root.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
  }
}
