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

import com.github._1c_syntax.bsl.reader.MDMerger;
import com.github._1c_syntax.bsl.reader.MDOReader;
import com.github._1c_syntax.bsl.reader.SourcePaths;
import com.github._1c_syntax.bsl.types.ConfigurationSource;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FilenameUtils;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@UtilityClass
@Slf4j
public class MDClasses {

  static final Pattern SEARCH_CONFIGURATION = Pattern.compile("Configuration\\.(xml|mdo)$");
  private static final Pattern SEARCH_EX_RES =
    Pattern.compile("[a-zA-Zа-яА-Я0-9_ёЁ]+?(?<!Configuration)\\.(xml|mdo)$");

  /**
   * Создает пустую конфигурацию
   *
   * @return Пустая конфигурация
   */
  public MDClass createConfiguration() {
    return Configuration.EMPTY;
  }

  /**
   * Создает пустой внешний отчет
   *
   * @return Пустой внешний отчет
   */
  public ExternalSource createExternalReport() {
    return ExternalReport.EMPTY;
  }

  /**
   * Создает конфигурацию или расширение по указанному пути
   *
   * @param path Путь к корню проекта
   * @return Конфигурация или расширение
   */
  public MDClass createConfiguration(Path path) {
    return createConfiguration(path, MDCReadSettings.DEFAULT);
  }

  /**
   * Создает конфигурацию или расширение по указанному пути
   *
   * @param path         Путь к корню проекта
   * @param readSettings Настройки чтения
   * @return Конфигурация или расширение
   */
  public MDClass createConfiguration(Path path, MDCReadSettings readSettings) {
    // базовое состояние фиксируется ДО разбора: файл, изменённый во время разбора,
    // получит устаревший маркер и будет перечитан следующим update()
    var baseline = captureSourceStateBaseline(path, readSettings);
    var result = MDOReader.readConfiguration(path, readSettings);
    attachSourceState(result, baseline);
    return result;
  }

  /**
   * Создает внешнюю обработку или внешний отчет по указанному пути
   *
   * @param mdoPath Путь к файлу описания обработки или отчета
   * @return Конфигурация или расширение
   */
  public MDClass createExternalSource(Path mdoPath) {
    return createExternalSource(mdoPath, MDCReadSettings.SKIP_SUPPORT);
  }

  /**
   * Создает внешнюю обработку или внешний отчет по указанному пути
   *
   * @param mdoPath      Путь к файлу описания обработки или отчета
   * @param readSettings Настройки чтения
   * @return Конфигурация или расширение
   */
  public MDClass createExternalSource(Path mdoPath, MDCReadSettings readSettings) {
    // базовое состояние фиксируется ДО разбора: файл, изменённый во время разбора,
    // получит устаревший маркер и будет перечитан следующим update();
    // путь файла описания фиксируется в состоянии: перечитывание идёт именно
    // по нему, выбор соседнего описания недопустим
    var baseline = captureSourceStateBaseline(mdoPath, readSettings);
    if (baseline != null) {
      baseline = baseline.withDescriptorPath(mdoPath.toAbsolutePath().normalize());
    }
    var result = MDOReader.readExternalSource(mdoPath, readSettings);
    attachSourceState(result, baseline);
    return result;
  }

  /**
   * Возвращает список конфигураций\расширений в указанном каталоге исходных файлов
   *
   * @param sourcePath каталог исходных файлов
   * @return Список прочитанных контейнеров конфигураций и расширений
   */
  public List<MDClass> createConfigurations(Path sourcePath) {
    return createConfigurations(sourcePath, MDCReadSettings.DEFAULT);
  }

  /**
   * Читает каталог проекта и
   * - возвращает объект MDClass, если содержится только один объект MDC
   * - возвращает объединенную конфигурацию с расширениями
   * - возвращает объединение расширений с пустой конфигурацией
   *
   * @param sourcePath Путь к каталогу исходников
   * @return Результат чтения решения
   */
  public Solution createSolution(Path sourcePath) {
    return createSolution(sourcePath, MDCReadSettings.DEFAULT);
  }

  /**
   * Читает каталог проекта и
   * - возвращает Solution с единственной конфигурацией, если содержится только один объект MDC
   * - возвращает Solution с объединенной конфигурацией и расширениями
   * - возвращает Solution с объединением расширений с пустой конфигурацией
   *
   * @param sourcePath   Путь к каталогу исходников
   * @param readSettings Настройки чтения проекта
   * @return Результат чтения решения
   */
  public Solution createSolution(Path sourcePath, MDCReadSettings readSettings) {
    // базовое состояние решения фиксируется ДО разбора контейнеров: файлы,
    // изменённые во время разбора и слияния, получат устаревшие маркеры
    // и будут перечитаны следующим update()
    var baseline = captureSolutionSourceStateBaseline(sourcePath, readSettings);
    // Парное чтение: каждый файл конфигурации читается один раз, и его путь
    // запоминается в индексе членства решения — членство фиксируется
    // независимо от доступности базового состояния контейнера: отказанный
    // снимок не скрывает членство
    var pairs = findFiles(sourcePath, SEARCH_CONFIGURATION).parallelStream()
      .map(path -> new ConfigFilePair(
        path.toAbsolutePath().normalize(),
        createConfiguration(path, readSettings)))
      .toList();
    var mdcs = pairs.stream().map(ConfigFilePair::container).toList();
    var membershipIndex = pairs.stream()
      .filter(pair -> pair.container() instanceof CF)
      .filter(pair -> pair.container() != Configuration.EMPTY)
      .collect(Collectors.toMap(
        ConfigFilePair::configFile,
        pair -> (CF) pair.container(),
        (first, second) -> first));

    if (!mdcs.isEmpty()) {
      if (mdcs.size() == 1) {
        var mdc = mdcs.getFirst();
        if (mdc instanceof Configuration cf) {
          var solution = buildSolution(cf, Collections.emptyList(), membershipIndex);
          attachSourceStateToSolution(solution, baseline);
          return solution;
        }
        if (mdc instanceof ConfigurationExtension ext) {
          var solution = buildSolution(Configuration.EMPTY, List.of(ext), membershipIndex);
          attachSourceStateToSolution(solution, baseline);
          return solution;
        }

        // заглушка, если получилось что-то странное
        return Solution.EMPTY;
      }

      // решение содержит несколько компонент, разделяем
      var base = mdcs.stream()
        .filter(Configuration.class::isInstance)
        .map(Configuration.class::cast)
        .findFirst()
        .orElse(Configuration.EMPTY);

      var extensions = mdcs.stream()
        .filter(ConfigurationExtension.class::isInstance)
        .map(ConfigurationExtension.class::cast)
        .toList();

      // что-то странное прочли
      if (!base.isEmpty() || !extensions.isEmpty()) {
        var solution = buildSolution(base, extensions, membershipIndex);
        attachSourceStateToSolution(solution, baseline);
        return solution;
      }
    }

    return Solution.EMPTY;
  }

  /**
   * Возвращает список конфигураций\расширений в указанном каталоге исходных файлов
   *
   * @param sourcePath   каталог исходных файлов
   * @param readSettings Настройки чтения
   * @return Список прочитанных контейнеров конфигураций и расширений
   */
  public List<MDClass> createConfigurations(Path sourcePath, MDCReadSettings readSettings) {
    return findFiles(sourcePath, SEARCH_CONFIGURATION).parallelStream()
      .map(path -> createConfiguration(path, readSettings))
      .toList();
  }

  /**
   * Возвращает список внешних отчетов и обработок в указанном каталоге исходных файлов
   *
   * @param sourcePath каталог исходных файлов
   * @return Список прочитанных контейнеров внешних отчетов и обработок
   */
  public List<MDClass> createExternalSources(Path sourcePath) {
    return createExternalSources(sourcePath, MDCReadSettings.DEFAULT);
  }

  /**
   * Возвращает список внешних отчетов и обработок в указанном каталоге исходных файлов
   *
   * @param sourcePath   каталог исходных файлов
   * @param readSettings Настройки чтения
   * @return Список прочитанных контейнеров внешних отчетов и обработок
   */
  public List<MDClass> createExternalSources(Path sourcePath, MDCReadSettings readSettings) {
    return findFiles(sourcePath, SEARCH_EX_RES).parallelStream()
      .map((Path mdoPath) -> {
        // базовое состояние фиксируется ДО разбора: файл, изменённый во время
        // разбора, получит устаревший маркер и будет перечитан update();
        // путь файла описания фиксируется в состоянии: перечитывание идёт
        // именно по нему, выбор соседнего описания недопустим
        var baseline = captureSourceStateBaseline(mdoPath, readSettings);
        if (baseline != null) {
          baseline = baseline.withDescriptorPath(mdoPath.toAbsolutePath().normalize());
        }
        var result = MDOReader.readExternalSource(mdoPath, readSettings);
        attachSourceState(result, baseline);
        return result;
      })
      .toList();
  }

  /**
   * Возвращает список контейнеров метаданных в указанном каталоге исходных файлов
   *
   * @param sourcePath каталог исходных файлов
   * @return Список прочитанных контейнеров
   */
  public List<MDClass> create(Path sourcePath) {
    return create(sourcePath, MDCReadSettings.DEFAULT);
  }

  /**
   * Возвращает список контейнеров метаданных в указанном каталоге исходных файлов
   *
   * @param sourcePath   каталог исходных файлов
   * @param readSettings Настройки чтения
   * @return Список прочитанных контейнеров
   */
  public List<MDClass> create(Path sourcePath, MDCReadSettings readSettings) {
    var result = new ArrayList<>(createConfigurations(sourcePath, readSettings));
    result.addAll(createExternalSources(sourcePath, readSettings));
    return result;
  }

  /**
   * Фиксирует базовое состояние дерева исходников ДО разбора контейнера
   * (маркеры файлов mtime+size): {@code update()} сверяет с ними свежий обход
   * и находит изменённые файлы. Базовое состояние снимается до разбора: файл,
   * изменённый во время разбора, получает устаревший маркер и будет перечитан
   * следующим {@code update()} — консервативно, не более одного лишнего
   * перечитывания. Фиксация выполняется только при включённой опции
   * {@link MDCReadSettings#trackChanges()} — иначе режим простого сканирования
   * без кеша изменений. Исключение обхода или разбора состава (битый соседний
   * файл) не ломает чтение: базовое состояние не фиксируется, контейнер
   * возвращается как прочитанный.
   *
   * @param path         путь к корню исходников или к файлу описания внешнего источника
   * @param readSettings настройки чтения
   * @return зафиксированное состояние или {@code null} — трекинг выключен,
   *         корень не выводится, источник дескриптора не совпадает с источником
   *         корня либо обход не удался
   */
  private @Nullable SourceState captureSourceStateBaseline(Path path, MDCReadSettings readSettings) {
    if (path == null || !readSettings.trackChanges()) {
      return null;
    }
    // корень выводится так же, как у ридера: маркеры покрывают тот же набор файлов
    var root = SourcePaths.sourceRoot(path);
    if (root == null) {
      return null;
    }
    // источник явного дескриптора должен совпадать с источником корня: ридер
    // выбирает формат по имени файла описания, а корень определяется по каталогу
    // (Конфигуратор приоритетнее EDT). При расхождении базовое состояние
    // фиксируется для чужого формата, и update() применит его состав к модели —
    // состояние не фиксируется вовсе. Внешние источники (EMPTY) не проверяются:
    // их чтение не зависит от формата корня
    var pathSource = MDOReader.getConfigurationSourceByPath(path.toAbsolutePath().normalize());
    var rootSource = MDOReader.getConfigurationSourceByPath(root);
    if (pathSource != ConfigurationSource.EMPTY && pathSource != rootSource) {
      LOGGER.warn("Источник дескриптора {} не совпадает с источником корня {}: "
        + "базовое состояние чтения не фиксируется", path, root);
      return null;
    }
    try {
      return SourceState.capture(root, readSettings);
    } catch (RuntimeException e) {
      // битый файл / ошибка ввода-вывода / исключение парсера состава не должны
      // ломать чтение контейнера: контейнер возвращается как прочитанный,
      // маркеры просто не фиксируются
      LOGGER.warn("Не удалось зафиксировать метаданные чтения исходников: {}", root, e);
      return null;
    }
  }

  /**
   * Прикрепляет зафиксированное базовое состояние к прочитанному контейнеру.
   * Пустышки (EMPTY) пропускаются — они разделяемые, изменение запрещено;
   * {@code null} базовое состояние (трекинг выключен или обход не удался)
   * прикреплять нечему.
   *
   * @param result прочитанный контейнер
   * @param state  базовое состояние или {@code null}
   */
  private void attachSourceState(MDClass result, @Nullable SourceState state) {
    if (state == null || result == Configuration.EMPTY || result == ExternalReport.EMPTY) {
      return;
    }
    if (result instanceof Configuration configuration) {
      configuration.setSourceState(state);
    } else if (result instanceof ConfigurationExtension extension) {
      extension.setSourceState(state);
    } else if (result instanceof ExternalReport report) {
      report.setSourceState(state);
    } else if (result instanceof ExternalDataProcessor processor) {
      processor.setSourceState(state);
    }
  }

  /**
   * Фиксирует базовое состояние дерева исходников всего решения ДО разбора
   * контейнеров (маркеры файлов mtime+size): {@code update()} сверяет с ними
   * свежий обход и находит изменённые файлы. Фиксация выполняется только при
   * включённой опции {@link MDCReadSettings#trackChanges()} — иначе режим
   * простого сканирования без кеша изменений. Исключение обхода не ломает
   * чтение: базовое состояние не фиксируется, решение возвращается как прочитанное.
   *
   * @param sourcePath   каталог исходников решения
   * @param readSettings настройки чтения проекта
   * @return зафиксированное состояние или {@code null} — трекинг выключен
   *         либо обход не удался
   */
  private @Nullable SourceState captureSolutionSourceStateBaseline(Path sourcePath, MDCReadSettings readSettings) {
    if (!readSettings.trackChanges()) {
      return null;
    }
    try {
      return SourceState.capture(sourcePath, readSettings);
    } catch (RuntimeException e) {
      // ошибка обхода / ввода-вывода не должна ломать чтение решения:
      // решение возвращается как прочитанное, маркеры просто не фиксируются
      LOGGER.warn("Не удалось зафиксировать метаданные чтения исходников решения: {}", sourcePath, e);
      return null;
    }
  }

  /**
   * Прикрепляет базовое состояние к прочитанному решению. Пустышку (EMPTY)
   * пропускаем — изменение запрещено; {@code null} базовое состояние
   * прикреплять нечему.
   *
   * @param solution прочитанное решение
   * @param state    базовое состояние или {@code null}
   */
  private void attachSourceStateToSolution(Solution solution, @Nullable SourceState state) {
    if (state == null || solution == Solution.EMPTY) {
      return;
    }
    solution.setSourceState(state);
  }

  List<Path> findFiles(Path sourcePath, Pattern pattern) {
    return findFilesTracked(sourcePath, pattern).files();
  }

  /**
   * Обход дерева исходников с отслеживанием полноты: каталоги с отказом доступа
   * пропускаются, но факт пропуска попадает в результат. Потребитель частичного
   * результата (например, {@link Solution#update()}) не считает контейнеры с
   * непроверенным членством исчезнувшими — членство не подтверждено, а не удалено
   *
   * @param sourcePath каталог исходных файлов
   * @param pattern    шаблон имени файла
   * @return найденные файлы и признак полноты обхода
   */
  FindFilesResult findFilesTracked(Path sourcePath, Pattern pattern) {
    var excludeFolders = mdoTypeGroupNames();
    excludeFolders.add("Ext");
    List<Path> listPath = new ArrayList<>();
    var complete = new boolean[]{true};

    try {
      Files.walkFileTree(sourcePath, new SimpleFileVisitor<>() {
        @Override
        public FileVisitResult visitFileFailed(Path file, IOException exc) {
          if (exc instanceof AccessDeniedException) {
            LOGGER.warn("Skipping directory (access denied): {}", file);
            complete[0] = false;
            return FileVisitResult.CONTINUE;
          }
          throw new UncheckedIOException(exc);
        }

        @Override
        public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) {
          return handleFile(path, attrs, excludeFolders, pattern, listPath);
        }
      });
    } catch (IOException e) {
      LOGGER.error("Error reading files", e);
      complete[0] = false;
    }

    return new FindFilesResult(List.copyOf(listPath), complete[0]);
  }

  /**
   * Результат обхода дерева исходников: найденные файлы и признак полноты.
   * Частичный обход (отказ доступа к каталогу, ошибка чтения) — список файлов
   * неполон: членство объекта в составе не подтверждено и не опровергнуто
   *
   * @param files    найденные файлы
   * @param complete обход выполнен полностью (без пропущенных каталогов)
   */
  record FindFilesResult(List<Path> files, boolean complete) {
  }

  /**
   * Пара «путь файла конфигурации → прочитанный из него контейнер» при парном
   * чтении решения: путь файла попадает в индекс членства, контейнер — в состав
   * решения
   *
   * @param configFile путь файла конфигурации (абсолютная нормализованная форма)
   * @param container  контейнер, прочитанный из файла, или {@code null}
   */
  private record ConfigFilePair(Path configFile, MDClass container) {
  }

  private static FileVisitResult handleFile(Path path, BasicFileAttributes attrs,
                                             Set<String> excludeFolders, Pattern pattern,
                                             List<Path> listPath) {
    if (!attrs.isRegularFile()) {
      return FileVisitResult.CONTINUE;
    }

    var parentName = path.getParent().getFileName().toString();
    var parentParentName = "";
    if (path.getParent().getParent() != null && path.getParent().getParent().getFileName() != null) {
      parentParentName = path.getParent().getParent().getFileName().toString();
    }

    if (excludeFolders.contains(parentName) || excludeFolders.contains(parentParentName)) {
      return FileVisitResult.CONTINUE;
    }
    var fileName = path.getFileName().toString();
    var ext = FilenameUtils.getExtension(fileName);
    if (!("xml".equals(ext) || "mdo".equals(ext))) {
      return FileVisitResult.CONTINUE;
    }

    if (pattern.matcher(fileName).matches()) {
      listPath.add(path);
    }
    return FileVisitResult.CONTINUE;
  }

  private Set<String> mdoTypeGroupNames() {
    return Arrays.stream(MDOType.values())
      .filter(type -> type != MDOType.EXTERNAL_REPORT
        && type != MDOType.EXTERNAL_DATA_PROCESSOR
        && type != MDOType.UNKNOWN
      )
      .map(MDOType::groupName)
      .collect(Collectors.toSet());
  }

  private static Solution buildSolution(
    Configuration base, List<ConfigurationExtension> extensions, Map<Path, CF> membershipIndex) {
    if (extensions.isEmpty()) {
      var provenance = new HashMap<MdoReference, ObjectProvenance>();
      base.getChildrenByMdoRef().forEach((ref, md) ->
        provenance.put(ref, ObjectProvenance.builder()
          .ownerRef(base.getMdoReference())
          .objectBelonging(md.getObjectBelonging())
          .build()));
      return Solution.builder()
        .mergedConfiguration(base)
        .baseConfiguration(base)
        .provenance(Collections.unmodifiableMap(provenance))
        .membershipIndex(membershipIndex)
        .build();
    }

    var mergeResult = MDMerger.mergeAll(base, extensions);
    return Solution.builder()
      .mergedConfiguration(mergeResult.configuration())
      .baseConfiguration(base)
      .extensions(extensions)
      .provenance(mergeResult.provenance())
      .membershipIndex(membershipIndex)
      .build();
  }
}
