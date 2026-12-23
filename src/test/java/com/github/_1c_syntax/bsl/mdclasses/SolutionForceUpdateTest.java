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
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code Solution.forceUpdate()} — принудительное обновление всего решения в обход
 * маркеров. Метод объявлен в классе {@code Solution} собственным: он перекрыл бы
 * делегирование {@code @Delegate} от {@code mergedConfiguration} — делегированная копия
 * {@code Configuration.forceUpdate()} работала бы на merge-результате и была
 * деструктивной (перечитывание состава БАЗЫ заменяло бы детей merge-контейнера
 * составом базы, объекты расширений терялись бы из объединённого представления).
 * <p>
 * Кейсы: (a) без изменений на диске — отчёт непустой и без ошибок, merged-представление
 * сохраняет и объекты базы, и объекты расширений (ключевая регресс-ловушка), данные
 * свежие (новые экземпляры), идентичность решения и контейнеров сохранена, маркеры
 * свежие (последующий {@code update()} пуст); (b) ложный пропуск в расширении:
 * посимвольная мутация файла объекта той же длины + восстановление mtime —
 * {@code solution.update()} слеп, {@code solution.forceUpdate()} применяет изменение;
 * (c) защитные случаи {@code Solution.EMPTY} / решение без SourceState — отчёт с ошибкой,
 * мутаций нет; (d) состав при force: новый подпроект расширения обнаружен и включён
 * (отчёт содержит CREATED).
 * <p>
 * Учитывается предсуществующее поведение фикстур EDT: встроенный объект
 * {@code <languages>} есть в дочерних объектах контейнера (механизм ридера), но вне
 * состава — при принудительном перечитывании он выходит из дочерних объектов
 * (задокументированное расхождение ридера и состава, см.
 * {@code ConfigurationExtensionUpdateTest}). Мутации ФС — только на копиях
 * EDT-фикстура sol1 в {@code @TempDir}.
 */
class SolutionForceUpdateTest {

  private static final Path SOL1_FIXTURE = Path.of("src", "test", "resources", "solutions", "sol1");

  private static final MdoReference CATALOG3_REF = MdoReference.create(MDOType.CATALOG, "Расш1_Справочник3");

  /**
   * Встроенный объект {@code <languages>} файла конфигурации: в дочерних объектах
   * контейнера есть (механизм ридера EDT); читатель состава вычленяет имя из узла
   * {@code <languages>} — язык входит в состав и при принудительном обновлении
   * переиспользуется (идентичность сохраняется: отдельного файла для
   * перечитывания нет).
   */
  private static final MdoReference LANGUAGE_REF = MdoReference.create(MDOType.LANGUAGE, "Русский");

  // ==================== (a) без изменений на диске ====================

  @Test
  void forceUpdateWithoutDiskChangesPreservesMergedViewAndRefreshesData(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1; на диске с момента чтения ничего не менялось
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var oldMerged = solution.getMergedConfiguration();
    var oldChildren = List.copyOf(oldMerged.getChildren());
    var refsBefore = new HashSet<MdoReference>();
    for (var child : oldChildren) {
      refsBefore.add(child.getMdoReference());
    }
    var oldBase = solution.getBaseConfiguration();
    var ext1 = findExtension(solution, "Расширение1");
    var ext2 = findExtension(solution, "Расширение2");

    // when
    var report = solution.forceUpdate();

    // then: отчёт НЕ пустой (все контейнеры перечитаны полностью) и БЕЗ ошибок
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.isEmpty()).isFalse();

    // и: merged-представление сохранило И объекты базы, И объекты расширений
    // (ключевая регресс-ловушка: делегированный Configuration.forceUpdate() на
    // merge-результате заменил бы детей составом базы — объекты расширений потеряны)
    var mergedAfter = solution.getMergedConfiguration();
    assertThat(mergedAfter).isNotSameAs(oldMerged);
    var refsAfter = new HashSet<MdoReference>();
    for (var child : mergedAfter.getChildren()) {
      refsAfter.add(child.getMdoReference());
    }
    assertThat(refsAfter).contains(CATALOG3_REF);
    // встроенный <languages> остаётся в дочерних объектах: входит в состав,
    // переиспользуется при force (идентичность сохранена)
    assertThat(refsAfter).contains(LANGUAGE_REF);
    var expectedRefs = new HashSet<>(refsBefore);
    assertThat(refsAfter).containsExactlyInAnyOrderElementsOf(expectedRefs);

    // и: данные свежие — все дочерние объекты НОВЫЕ экземпляры; встроенный
    // <languages> переиспользован при force — идентичность сохранена
    for (var childBefore : oldChildren) {
      if (LANGUAGE_REF.equals(childBefore.getMdoReference())) {
        var afterLanguage = mergedAfter.getChildren().stream()
          .filter(child -> LANGUAGE_REF.equals(child.getMdoReference()))
          .findFirst()
          .orElseThrow(() -> new AssertionError("Встроенный <languages> пропал из состава"));
        assertThat(afterLanguage).isSameAs(childBefore);
        continue;
      }
      var after = mergedAfter.getChildren().stream()
        .filter(child -> child.getMdoReference().equals(childBefore.getMdoReference()))
        .findFirst()
        .orElseThrow(() -> new AssertionError("Дочерний объект пропал из состава: " + childBefore.getMdoReference()));
      assertThat(after).isNotSameAs(childBefore);
    }

    // и: идентичность решения сохранена (обновление на месте): базовая конфигурация
    // и расширения — те же экземпляры (их собственный forceUpdate перечитывает их на месте)
    assertThat(solution.getBaseConfiguration()).isSameAs(oldBase);
    assertThat(findExtension(solution, "Расширение1")).isSameAs(ext1);
    assertThat(findExtension(solution, "Расширение2")).isSameAs(ext2);

    // и: маркеры свежие — последующий update() без изменений возвращает пустой отчёт
    assertThat(solution.update().isEmpty()).isTrue();
  }

  // ==================== (b) ложный пропуск mtime+size (ключевой кейс) ====================

  @Test
  void forceUpdateDetectsSameSizeContentChangeInExtensionWithRestoredMtime(@TempDir Path tempDir) throws IOException {
    // given: посимвольная мутация файла объекта расширения той же длины в байтах
    // (синоним ru: Справочник3 -> Справочник4) + восстановление исходного mtime
    // (образец — ConfigurationForceUpdateTest.forceUpdateOnExtensionDetectsSameSizeContentChangeWithRestoredMtime)
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(solution.getMergedConfiguration(), "Расш1_Справочник3");
    assertThat(oldCatalog.getSynonym().get("ru")).isEqualTo("Справочник3");

    var objectFile = root.resolve("Расширение1").resolve("src").resolve("Catalogs")
      .resolve("Расш1_Справочник3").resolve("Расш1_Справочник3.mdo");
    var originalMtime = Files.getLastModifiedTime(objectFile);
    var originalSize = Files.size(objectFile);
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<value>Справочник3</value>", "<value>Справочник4</value>"));
    Files.setLastModifiedTime(objectFile, originalMtime);

    // и: детерминированные факты — размер тот же, маркер (mtime+size) совпадает
    assertThat(Files.size(objectFile)).isEqualTo(originalSize);
    assertThat(solution.getSourceState().isCurrent(objectFile)).isTrue();

    // и: ложный пропуск — solution.update() слеп к изменению: пустой отчёт, модель устарела
    assertThat(solution.update().isEmpty()).isTrue();
    assertThat(findCatalog(solution.getMergedConfiguration(), "Расш1_Справочник3")).isSameAs(oldCatalog);
    assertThat(oldCatalog.getSynonym().get("ru")).isEqualTo("Справочник3");

    // when: принудительное обновление в обход маркеров
    var report = solution.forceUpdate();

    // then: изменение обнаружено и применено — данные свежие в merged-представлении
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).anySatisfy(change -> {
      assertThat(change.kind()).isEqualTo(UpdateReport.Kind.RELOADED);
      assertThat(change.mdoReference()).isEqualTo(CATALOG3_REF);
    });
    var freshCatalog = findCatalog(solution.getMergedConfiguration(), "Расш1_Справочник3");
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.getSynonym().get("ru")).isEqualTo("Справочник4");

    // и: данные старого экземпляра не перезаписаны
    assertThat(oldCatalog.getSynonym().get("ru")).isEqualTo("Справочник3");

    // и: маркеры свежие — последующий update() возвращает пустой отчёт
    assertThat(solution.update().isEmpty()).isTrue();
  }

  // ==================== (c) защитные случаи ====================

  @Test
  void forceUpdateOnEmptySolutionReportsErrorWithoutMutations() {
    // when: forceUpdate() на пустышке (EMPTY)
    var report = Solution.EMPTY.forceUpdate();

    // then: отчёт с ошибкой (защитная проверка уровня решения), изменений нет; EMPTY не мутирован
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("Решение не читалось с диска"));
    assertThat(report.getChanges()).isEmpty();
    assertThat(Solution.EMPTY.getMergedConfiguration()).isSameAs(Configuration.EMPTY);
    assertThat(Solution.EMPTY.getExtensions()).isEmpty();
    assertThat(Solution.EMPTY.getSourceState()).isNull();
  }

  @Test
  void forceUpdateWithoutSourceStateReportsError() {
    // given: решение без метаданных чтения (sourceState отсутствует)
    var solution = Solution.builder()
      .mergedConfiguration(Configuration.EMPTY)
      .build();

    // when
    var report = solution.forceUpdate();

    // then: отчёт с ошибкой, изменений нет
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getChanges()).isEmpty();
  }

  // ==================== (d) состав при force ====================

  @Test
  void forceUpdateDiscoversNewExtensionSubproject(@TempDir Path tempDir) throws IOException {
    // given: решение из копии sol1; добавлен подпроект расширения Расширение3 —
    // копия Расширение1 (в файле конфигурации копии исправлены uuid и имя;
    // имена дочерних объектов сохранены — новое расширение модифицирует те же объекты)
    // (образец — SolutionUpdateTest.updateDiscoversNewExtensionSubproject)
    var root = copySol1(tempDir);
    var solution = MDClasses.createSolution(root, MDCReadSettings.TRACK_CHANGES);
    var oldExtensions = solution.getExtensions();
    assertThat(oldExtensions).hasSize(2);

    var ext3Dir = root.resolve("Расширение3");
    PathUtils.copyDirectory(root.resolve("Расширение1"), ext3Dir);
    var ext3ConfigFile = ext3Dir.resolve("src").resolve("Configuration").resolve("Configuration.mdo");
    Files.writeString(ext3ConfigFile, Files.readString(ext3ConfigFile)
      .replace("49b29d30-70f0-4b31-a6b9-5058e55510f2", UUID.randomUUID().toString())
      .replace("<name>Расширение1</name>", "<name>Расширение3</name>")
      .replace("<value>Расширение1</value>", "<value>Расширение3</value>"));

    // when: принудительное обновление — перечитывание состава обнаруживает новый подпроект
    var report = solution.forceUpdate();

    // then: ошибок нет; отчёт содержит изменение состава — новое расширение
    // (CREATED, ссылка самого расширения; изменения состава добавляются последними)
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).anySatisfy(change -> {
      assertThat(change.kind()).isEqualTo(UpdateReport.Kind.CREATED);
      assertThat(change.mdoReference()).isEqualTo(MdoReference.create(MDOType.CONFIGURATION, "Расширение3"));
    });

    // и: новое расширение дописано в конец списка (применяется последним при слиянии),
    // список — новый экземпляр (подмена полей)
    assertThat(solution.getExtensions()).hasSize(3);
    assertThat(solution.getExtensions()).isNotSameAs(oldExtensions);
    var ext3 = findExtension(solution, "Расширение3");
    assertThat(solution.getExtensions().getLast()).isSameAs(ext3);

    // и: объекты нового расширения в merged-представлении
    // (расширение модифицирует те же объекты, что и Расширение1)
    var merged = solution.getMergedConfiguration();
    assertThat(merged.findChild(CATALOG3_REF)).isPresent();

    // и: маркеры решения покрывают новый подпроект (файл конфигурации)
    assertThat(solution.getSourceState().isCurrent(ext3ConfigFile)).isTrue();
  }

  // ==================== helpers ====================

  private static Path copySol1(Path tempDir) throws IOException {
    var root = tempDir.resolve("sol1");
    PathUtils.copyDirectory(SOL1_FIXTURE, root);
    return root;
  }

  private static Catalog findCatalog(Configuration cf, String name) {
    return cf.getCatalogs().stream()
      .filter(catalog -> name.equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }

  private static ConfigurationExtension findExtension(Solution solution, String name) {
    return solution.getExtensions().stream()
      .filter(ext -> name.equals(ext.getName()))
      .findFirst()
      .orElseThrow();
  }
}