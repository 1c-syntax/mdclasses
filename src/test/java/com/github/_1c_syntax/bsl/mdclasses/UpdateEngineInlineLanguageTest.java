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
 * Встроенные языки EDT (узел {@code <languages>} в файле конфигурации)
 * в {@link UpdateEngine}: у языка нет собственного дескриптора и отдельного
 * файла исходников — данные берутся из свежего чтения контейнера, а не из
 * standalone-чтения или переиспользования старого экземпляра.
 * Кейсы: (1) код языка изменён в файле конфигурации — данные языка свежие,
 * заменённый встроенный язык репортится отдельным изменением RELOADED
 * (контейнер — первым); (2) заголовок расширения изменён, данные языка не
 * тронуты — идентичность языка сохранена; (3) новый встроенный язык добавлен
 * в файл конфигурации после чтения модели — язык репортится CREATED со
 * свежими данными, неизменённые языки сохраняют идентичность (и для update(),
 * и для update(paths) с явным списком только из файлов объектов);
 * (4) новый встроенный язык при forceUpdate — язык восстановлен из данных
 * свежего контейнера. Мутации ФС — только на копиях EDT-фикстура в {@code @TempDir}.
 */
class UpdateEngineInlineLanguageTest {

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
  void updateRefreshesInlineEdtLanguageOnLanguageCodeChange(@TempDir Path tempDir) throws IOException {
    // given: EDT-расширение со встроенным языком (узел <languages> в файле
    // конфигурации): у языка нет отдельного файла исходников, перечитывание
    // затронутых объектов его не даёт — дельта переиспользует старый экземпляр
    var root = copyExtensionFixture(tempDir);
    var ext = (ConfigurationExtension) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldLanguage = (Language) ext.findChild(LANGUAGE_REF).orElseThrow();
    assertThat(oldLanguage.getLanguageCode()).isEqualTo("ru");

    // when: код языка изменён в файле конфигурации
    var compositionFile = root.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<languageCode>ru</languageCode>", "<languageCode>de</languageCode>"));
    var report = ext.update();

    // then: контейнер перечитан, данные языка свежие; заменённый встроенный
    // язык репортится отдельным изменением RELOADED (контейнер — первым)
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(ext.getMdoReference(), UpdateReport.Kind.RELOADED),
      new UpdateReport.Change(LANGUAGE_REF, UpdateReport.Kind.RELOADED));
    var freshLanguage = (Language) ext.findChild(LANGUAGE_REF).orElseThrow();
    assertThat(freshLanguage.getLanguageCode()).isEqualTo("de");
    assertThat(ext.getSourceState().isCurrent(compositionFile)).isTrue();
  }

  @Test
  void updatePreservesInlineEdtLanguageIdentityWhenDataUnchanged(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyExtensionFixture(tempDir);
    var ext = (ConfigurationExtension) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldLanguage = (Language) ext.findChild(LANGUAGE_REF).orElseThrow();

    // when: изменён заголовок расширения (префикс имени), данные языка не тронуты
    var compositionFile = root.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<namePrefix>Расш1_</namePrefix>", "<namePrefix>Расш1Новый_</namePrefix>"));
    var report = ext.update();

    // then: заголовок свежий, язык — тот же экземпляр (идентичность сохранена,
    // данные не изменились)
    assertThat(report.hasErrors()).isFalse();
    assertThat(ext.getNamePrefix()).isEqualTo("Расш1Новый_");
    assertThat(ext.findChild(LANGUAGE_REF)).containsSame(oldLanguage);
    assertThat(((Language) oldLanguage).getLanguageCode()).isEqualTo("ru");
  }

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
      .replace("  </languages>", "  </languages>\n  " + GERMAN_LANGUAGE_NODE));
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
      .replace("  </languages>", "  </languages>\n  " + GERMAN_LANGUAGE_NODE));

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
  void updateCreatesNewInlineEdtLanguageWithCrlfCompositionFile(@TempDir Path tempDir) throws IOException {
    // given: checkout Windows с core.autocrlf=true переводит LF-фикстуры в CRLF —
    // вставка языка обязана работать вне зависимости от окончаний строк файла
    var root = copyExtensionFixture(tempDir);
    var ext = (ConfigurationExtension) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldLanguage = (Language) ext.findChild(LANGUAGE_REF).orElseThrow();
    var compositionFile = compositionFile(root);
    // нормализация к CRLF идемпотентна: безопасна и для LF-фикстура, и для checkout Windows
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("\r\n", "\n").replace("\n", "\r\n"));
    assertThat(Files.readString(compositionFile)).contains("\r\n");

    // when: в файл конфигурации с CRLF-окончаниями дописан узел <languages>
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("  </languages>", "  </languages>\n  " + GERMAN_LANGUAGE_NODE));
    // вставка не должна молча становиться no-op на CRLF-содержимом
    assertThat(Files.readString(compositionFile)).contains("a1000000-0000-4000-8000-000000000001");
    var report = ext.update();

    // then: новый язык создан из данных свежего контейнера
    assertThat(report.hasErrors()).isFalse();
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
      .replace("  </languages>", "  </languages>\n  " + GERMAN_LANGUAGE_NODE));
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
