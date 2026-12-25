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
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Публичный метод {@code Configuration.forceUpdate()} /
 * {@code ConfigurationExtension.forceUpdate()} — принудительное обновление
 * в обход детекта по маркерам: всё дерево исходников считается изменённым,
 * полное перечитывание идёт через тот же конвейер, что и {@code update(paths)}.
 * <p>
 * Кейсы: (a) без изменений на диске — отчёт непустой (все объекты состава
 * RELOADED), идентичность контейнера сохранена, маркеры свежие (последующий
 * {@code update()} пуст); (b) ложный пропуск: посимвольная мутация той же
 * длины + восстановление исходного mtime — {@code update()} слеп к изменению,
 * {@code forceUpdate()} обнаруживает и применяет; (c) защитные случаи: контейнер без
 * SourceState (в т.ч. {@code Configuration.EMPTY}) — отчёт с ошибкой без
 * мутаций; (d) симметрия на EDT-фикстуре расширения: встроенный объект
 * {@code <languages>} входит в состав и переиспользуется — идентичность
 * сохранена (отдельного файла для перечитывания нет; см.
 * {@link ConfigurationExtensionUpdateTest}); (e) состав при force: новый файл
 * объекта вне состава файла конфигурации игнорируется без ошибок; (f) аварийные
 * случаи: битый файл состава и исчезнувшие целиком исходники объекта — сбой
 * перечитывания репортится ошибкой в отчёте, старый экземпляр сохраняется,
 * модель нетронута.
 * <p>
 * Фикстуры — те же, что у {@code ConfigurationUpdateTest} (designer) и
 * {@code ConfigurationExtensionUpdateTest} (edt). Мутации ФС — только на
 * копиях в {@code @TempDir} ({@link PathUtils#copyDirectory}).
 */
class ConfigurationForceUpdateTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");

  private static final Path EDT_CONFIGURATION_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "mdclasses", "configuration");

  private static final Path EXT_FIXTURE =
    Path.of("src", "test", "resources", "solutions", "sol1", "Расширение1");

  private static final String CATALOG_NAME = "Справочник1";
  private static final String EXT_CATALOG_NAME = "Расш1_Справочник3";

  private static final MdoReference CATALOG_REF = MdoReference.create(MDOType.CATALOG, CATALOG_NAME);

  /**
   * Встроенный объект {@code <languages>} файла конфигурации расширения: в дочерних
   * объектах контейнера есть (механизм ридера EDT); читатель состава вычленяет имя
   * из узла {@code <languages>} — язык входит в состав, но перечитыванию не
   * подлежит (отдельного файла нет): при обновлении переиспользуется,
   * идентичность сохраняется.
   */
  private static final MdoReference LANGUAGE_REF = MdoReference.create(MDOType.LANGUAGE, "Русский");

  // ==================== (a) без изменений на диске ====================

  @Test
  void forceUpdateWithoutDiskChangesReloadsAllObjectsAndKeepsContainerIdentity(@TempDir Path tempDir) throws IOException {
    // given: конфигурация из копии фикстура; на диске с момента чтения ничего не менялось
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var containerBefore = configuration;
    var childrenBefore = List.copyOf(configuration.getChildren());
    var containerRefBefore = configuration.getMdoReference();

    // when
    var report = configuration.forceUpdate();

    // then: отчёт НЕ пустой — RELOADED всех объектов состава (в порядке состава)
    // + RELOADED контейнера (файл конфигурации в списке force → заголовок перечитан)
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactlyElementsOf(
      expectedForceChanges(root, List.of(
        new UpdateReport.Change(containerRefBefore, UpdateReport.Kind.RELOADED))));

    // и: данные свежие — все дочерние объекты НОВЫЕ экземпляры (даже без изменений на диске)
    var childrenAfter = configuration.getChildren();
    assertThat(childrenAfter).hasSize(childrenBefore.size());
    for (var childBefore : childrenBefore) {
      var after = childrenAfter.stream()
        .filter(child -> child.getMdoReference().equals(childBefore.getMdoReference()))
        .findFirst()
        .orElseThrow(() -> new AssertionError("Дочерний объект пропал из состава: " + childBefore.getMdoReference()));
      assertThat(after).isNotSameAs(childBefore);
    }

    // и: идентичность контейнера сохранена (обновление на месте)
    assertThat(configuration).isSameAs(containerBefore);

    // и: маркеры свежие — последующий update() без изменений возвращает пустой отчёт
    assertThat(configuration.update().isEmpty()).isTrue();
  }

  // ==================== (b) ложный пропуск mtime+size (ключевой кейс) ====================

  @Test
  void forceUpdateDetectsSameSizeContentChangeWithRestoredMtime(@TempDir Path tempDir) throws IOException {
    // given: посимвольная мутация файла объекта той же длины в байтах
    // (DescriptionLength 25 -> 26) + восстановление исходного mtime
    // (образец — UpdateDetectionStrategyTest.sameSizeContentChangeWithRestoredMtimeIsFalseNegative)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    assertThat(oldCatalog.getDescriptionLength()).isEqualTo(25);

    var objectFile = root.resolve("Catalogs").resolve(CATALOG_NAME + ".xml");
    var originalMtime = Files.getLastModifiedTime(objectFile);
    var originalSize = Files.size(objectFile);
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<DescriptionLength>25</DescriptionLength>", "<DescriptionLength>26</DescriptionLength>"));
    Files.setLastModifiedTime(objectFile, originalMtime);

    // и: детерминированные факты — размер тот же, маркер (mtime+size) совпадает
    assertThat(Files.size(objectFile)).isEqualTo(originalSize);
    assertThat(configuration.getSourceState().isCurrent(objectFile)).isTrue();

    // и: ложный пропуск — update() слеп к изменению: пустой отчёт, модель устарела
    assertThat(configuration.update().isEmpty()).isTrue();
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
    assertThat(oldCatalog.getDescriptionLength()).isEqualTo(25);

    // when: force-обновление в обход маркеров
    var report = configuration.forceUpdate();

    // then: изменение обнаружено и применено — данные свежие, отчёт содержит RELOADED
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).anySatisfy(change -> {
      assertThat(change.kind()).isEqualTo(UpdateReport.Kind.RELOADED);
      assertThat(change.mdoReference()).isEqualTo(MdoReference.create(MDOType.CATALOG, CATALOG_NAME));
    });
    var freshCatalog = findCatalog(configuration);
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.getDescriptionLength()).isEqualTo(26);

    // и: данные старого экземпляра не перезаписаны
    assertThat(oldCatalog.getDescriptionLength()).isEqualTo(25);

    // и: маркеры свежие — последующий update() возвращает пустой отчёт
    assertThat(configuration.update().isEmpty()).isTrue();
  }

  // ==================== (e) состав при force: файл объекта вне состава ====================

  @Test
  void forceUpdateIgnoresObjectFileOutsideComposition(@TempDir Path tempDir) throws IOException {
    // given: новый файл объекта в дереве, но НЕ в составе файла конфигурации
    // (образец — кейс (b) ConfigurationUpdateEdgeCasesTest): состав читается только
    // из дочерних элементов файла конфигурации, поэтому пути нет в маппинге «файл — объект-владелец»
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var containerRefBefore = configuration.getMdoReference();
    var unknownFile = root.resolve("Catalogs").resolve("НовыйОбъект.xml");
    Files.writeString(unknownFile,
      "<MetaDataObject><Catalog><Name>НовыйОбъект</Name></Catalog></MetaDataObject>");

    // when
    var report = configuration.forceUpdate();

    // then: force не падает и не создаёт объект — файл вне состава игнорируется без ошибок:
    // RELOADED всех объектов прежнего состава + RELOADED контейнера, ошибок и CREATED нет
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactlyElementsOf(
      expectedForceChanges(root, List.of(
        new UpdateReport.Change(containerRefBefore, UpdateReport.Kind.RELOADED))));
    assertThat(configuration.findChild(MdoReference.create(MDOType.CATALOG, "НовыйОбъект"))).isEmpty();

    // и: новый файл засчитан полным перечитыванием дерева (маркер зафиксирован)
    assertThat(configuration.getSourceState().getMarkers()).containsKey(unknownFile);
    assertThat(configuration.getSourceState().isCurrent(unknownFile)).isTrue();
  }

  // ==================== (c) защитные случаи ====================

  @Test
  void forceUpdateOnEmptyConfigurationReturnsErrorReport() {
    // given: EMPTY не читался с диска — sourceState == null
    // when
    var report = Configuration.EMPTY.forceUpdate();

    // then: защитная проверка — Error-отчёт «Контейнер не читался с диска...», без исключения;
    // модель не тронута
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("Контейнер не читался с диска"));
    assertThat(report.getChanges()).isEmpty();
    assertThat(Configuration.EMPTY.getChildren()).isEmpty();
  }

  @Test
  void forceUpdateOnContainerWithoutSourceStateReturnsErrorReport() {
    // given: контейнер расширения, собранный через builder — sourceState == null
    // (константы EMPTY у ConfigurationExtension нет)
    var extension = ConfigurationExtension.builder().build();

    // when
    var report = extension.forceUpdate();

    // then: та же защитная проверка — Error-отчёт без мутаций
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("Контейнер не читался с диска"));
    assertThat(report.getChanges()).isEmpty();
    assertThat(extension.getChildren()).isEmpty();
  }

  // ==================== (d) симметрия на EDT-фикстуре расширения ====================

  @Test
  void forceUpdateOnExtensionReloadsCompositionObjectsAndKeepsEmbeddedLanguage(@TempDir Path tempDir) throws IOException {
    // given: расширение из копии фикстура; на диске с момента чтения ничего не менялось
    var root = copyExtensionFixture(tempDir);
    var ext = readExtension(root);
    var containerBefore = ext;
    var childrenBefore = List.copyOf(ext.getChildren());
    var containerRefBefore = ext.getMdoReference();

    // when
    var report = ext.forceUpdate();

    // then: RELOADED всех объектов состава + RELOADED контейнера; встроенный
    // <languages> входит в состав, но перечитыванию не подлежит (отдельного
    // файла нет) — переиспользован, в отчёте не фигурирует
    assertThat(report.hasErrors()).isFalse();
    var expected = expectedForceChanges(root, List.of(
      new UpdateReport.Change(containerRefBefore, UpdateReport.Kind.RELOADED)));
    expected.removeIf(change -> LANGUAGE_REF.equals(change.mdoReference()));
    assertThat(report.getChanges()).containsExactlyElementsOf(expected);

    // и: все дочерние объекты состава — НОВЫЕ экземпляры; встроенный <languages>
    // переиспользован — идентичность сохранена (отдельного файла для перечитывания нет)
    var childrenAfter = ext.getChildren();
    for (var childBefore : childrenBefore) {
      if (LANGUAGE_REF.equals(childBefore.getMdoReference())) {
        var afterLanguage = childrenAfter.stream()
          .filter(child -> LANGUAGE_REF.equals(child.getMdoReference()))
          .findFirst()
          .orElseThrow(() -> new AssertionError("Встроенный <languages> пропал из состава"));
        assertThat(afterLanguage).isSameAs(childBefore);
        continue;
      }
      var after = childrenAfter.stream()
        .filter(child -> child.getMdoReference().equals(childBefore.getMdoReference()))
        .findFirst()
        .orElseThrow(() -> new AssertionError("Дочерний объект пропал из состава: " + childBefore.getMdoReference()));
      assertThat(after).isNotSameAs(childBefore);
    }

    // и: идентичность контейнера сохранена (обновление на месте)
    assertThat(ext).isSameAs(containerBefore);

    // и: маркеры свежие — последующий update() без изменений возвращает пустой отчёт
    assertThat(ext.update().isEmpty()).isTrue();
  }

  @Test
  void forceUpdateOnExtensionDetectsSameSizeContentChangeWithRestoredMtime(@TempDir Path tempDir) throws IOException {
    // given: посимвольная мутация файла объекта расширения той же длины в байтах
    // (синоним: первая ASCII-цифра уходит в следующую, 3 -> 4) + восстановление исходного mtime
    var root = copyExtensionFixture(tempDir);
    var ext = readExtension(root);
    var oldCatalog = findCatalog(ext);
    assertThat(oldCatalog.getSynonym().get("ru")).isEqualTo("Справочник3");

    var objectFile = root.resolve("src").resolve("Catalogs")
      .resolve(EXT_CATALOG_NAME).resolve(EXT_CATALOG_NAME + ".mdo");
    var originalMtime = Files.getLastModifiedTime(objectFile);
    var originalSize = Files.size(objectFile);
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<value>Справочник3</value>", "<value>Справочник4</value>"));
    Files.setLastModifiedTime(objectFile, originalMtime);

    // и: детерминированные факты — размер тот же, маркер (mtime+size) совпадает
    assertThat(Files.size(objectFile)).isEqualTo(originalSize);
    assertThat(ext.getSourceState().isCurrent(objectFile)).isTrue();

    // и: ложный пропуск — update() слеп к изменению: пустой отчёт, модель устарела
    assertThat(ext.update().isEmpty()).isTrue();
    assertThat(findCatalog(ext)).isSameAs(oldCatalog);
    assertThat(oldCatalog.getSynonym().get("ru")).isEqualTo("Справочник3");

    // when: force-обновление в обход маркеров
    var report = ext.forceUpdate();

    // then: изменение обнаружено и применено — данные свежие
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).anySatisfy(change -> {
      assertThat(change.kind()).isEqualTo(UpdateReport.Kind.RELOADED);
      assertThat(change.mdoReference()).isEqualTo(MdoReference.create(MDOType.CATALOG, EXT_CATALOG_NAME));
    });
    var freshCatalog = findCatalog(ext);
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.getSynonym().get("ru")).isEqualTo("Справочник4");

    // и: данные старого экземпляра не перезаписаны
    assertThat(oldCatalog.getSynonym().get("ru")).isEqualTo("Справочник3");
  }

  // ==================== (f) аварийные случаи при force ====================

  @Test
  void forceUpdateReportsErrorWhenCompositionMalformed(@TempDir Path tempDir) throws IOException {
    // given: битый файл состава
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());
    var oldCatalog = findCatalog(configuration);
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, "<MetaDataObject>\n\t<Configuration>\n\t\t<Name>Незакрытый");

    // when: принудительное обновление — захват дерева читает битый состав
    var report = configuration.forceUpdate();

    // then: ошибка в отчёте; модель нетронута
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(compositionFile);
      assertThat(error.message()).contains("Не удалось прочитать состав контейнера");
    });
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
    assertThat(configuration.getChildren()).hasSize(childrenBefore.size());
  }

  @Test
  void forceUpdateReportsReloadFailureWhenObjectSourceDirectoryGone(@TempDir Path tempDir) throws IOException {
    // given: EDT-конфигурация; каталог исходников объекта исчез ЦЕЛИКОМ,
    // запись состава в файле конфигурации сохранена
    var root = tempDir.resolve("configuration");
    PathUtils.copyDirectory(EDT_CONFIGURATION_FIXTURE, root);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    PathUtils.deleteDirectory(root.resolve("src").resolve("Catalogs").resolve("Справочник1"));

    // when: принудительное обновление — объект в составе, но на диске нет ни
    // одного его файла: свежий захват дерева не даёт путь, принадлежащий объекту
    var report = configuration.forceUpdate();

    // then: сбой перечитывания зарепорчен (а не молчаливое переиспользование),
    // старый экземпляр сохранён
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).anySatisfy(error -> {
      assertThat(error.mdoReference()).isEqualTo(CATALOG_REF);
      assertThat(error.message()).contains("Не удалось перечитать объект");
    });
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
  }

  @Test
  void forceUpdateReportsReloadFailureWhenDesignerObjectSourceGone(@TempDir Path tempDir) throws IOException {
    // given: Designer-конфигурация; исходники объекта исчезли ЦЕЛИКОМ
    // (дескриптор и каталог), запись состава сохранена — прежние маркеры
    // фиксируют пути объекта, свежий захват дерева — нет
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    Files.delete(root.resolve("Catalogs").resolve("Справочник1.xml"));
    PathUtils.deleteDirectory(root.resolve("Catalogs").resolve("Справочник1"));

    // when: принудительное обновление
    var report = configuration.forceUpdate();

    // then: сбой перечитывания зарепорчен, старый экземпляр сохранён
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).anySatisfy(error -> {
      assertThat(error.mdoReference()).isEqualTo(CATALOG_REF);
      assertThat(error.message()).contains("Не удалось перечитать объект");
    });
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
  }

  // ==================== helpers ====================

  /**
   * Ожидаемый отчёт force-обновления без ошибок на диске: RELOADED всех объектов
   * состава (в порядке состава файла конфигурации) + additional — записи после состава
   * (DELETED объектов вне состава, RELOADED контейнера).
   */
  private static List<UpdateReport.Change> expectedForceChanges(Path root, List<UpdateReport.Change> additional) {
    var expected = new ArrayList<UpdateReport.Change>();
    for (var fullName : CompositionReader.of(root).compositionFullNames()) {
      expected.add(new UpdateReport.Change(refOf(fullName), UpdateReport.Kind.RELOADED));
    }
    expected.addAll(additional);
    return expected;
  }

  /** MdoReference из полного имени «Type.Имя» (как в ридерах: fromValue по префиксу) */
  private static MdoReference refOf(String fullName) {
    var dot = fullName.indexOf('.');
    var type = MDOType.fromValue(fullName.substring(0, dot)).orElseThrow();
    return MdoReference.create(type, fullName.substring(dot + 1));
  }

  private static Path copyDesignerFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("cf");
    PathUtils.copyDirectory(DESIGNER_CF_FIXTURE, root);
    return root;
  }

  @Test
  void forceUpdateOnEmptyTreeReportsMissingConfigurationFile(@TempDir Path tempDir) throws IOException {
    // given: конфигурация прочитана, затем дерево исходников опустело
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    try (var paths = Files.walk(root)) {
      for (var path : paths.sorted(Comparator.reverseOrder()).filter(p -> !p.equals(root)).toList()) {
        Files.delete(path);
      }
    }

    // when: forceUpdate при пустом дереве — захват возвращает пустой набор
    // файлов, обновление без проверки раньше завершилось бы no-work-выходом
    // с пустым отчётом (маскировка отсутствия файла конфигурации)
    var report = configuration.forceUpdate();

    // then: ошибка об отсутствующем файле конфигурации
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("Файл конфигурации отсутствует"));
    assertThat(report.getChanges()).isEmpty();
  }

  private static Path copyExtensionFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("ext");
    PathUtils.copyDirectory(EXT_FIXTURE, root);
    return root;
  }

  private static ConfigurationExtension readExtension(Path root) {
    return (ConfigurationExtension) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
  }

  private static Catalog findCatalog(Configuration configuration) {
    return configuration.getCatalogs().stream()
      .filter(catalog -> CATALOG_NAME.equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }

  private static Catalog findCatalog(ConfigurationExtension ext) {
    return ext.getCatalogs().stream()
      .filter(catalog -> EXT_CATALOG_NAME.equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }
}