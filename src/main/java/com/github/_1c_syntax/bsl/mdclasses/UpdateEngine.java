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

import com.github._1c_syntax.bsl.mdo.MD;
import com.github._1c_syntax.bsl.reader.MDOReader;
import com.github._1c_syntax.bsl.reader.SourcePaths;
import com.github._1c_syntax.bsl.types.ConfigurationSource;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import com.github._1c_syntax.bsl.types.ScriptVariant;
import lombok.experimental.UtilityClass;
import org.apache.commons.io.FilenameUtils;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Движок обновления контейнера модели.
 * <p>
 * Конвейер: detect → перечитывание затронутых объектов → delta → применение →
 * инвалидация кэшей → {@link UpdateReport}. Ошибка перечитывания объекта
 * исключает его из изменений; критическая ошибка подготовки прерывает
 * обновление, модель остаётся нетронутой.
 */
@UtilityClass
class UpdateEngine {

  /**
   * Фаза detect.
   * <p>
   * {@code changedFiles == null} (вход {@code update()}): сверка маркеров всех
   * файлов из SourceState; изменённый файл конфигурации помечает {@code compositionChanged}.
   * <p>
   * {@code changedFiles != null} (вход {@code update(paths)}): список доверяется
   * вызывающей стороне, маркеры не сверяются; крайние случаи:
   * путь вне корня → ошибка (объект не затрагивается); путь не в маппинге и не
   * файл конфигурации → {@code rescanRequired} (полное перечитывание дерева).
   * <p>
   * Путь файла конфигурации вычисляется по формату из SourceState (зафиксирован
   * при чтении), а не детектируется заново по наличию файлов на диске.
   */
  DetectResult detect(@Nullable Collection<Path> changedFiles, SourceState state) {
    var errors = new ArrayList<UpdateReport.Error>();
    var changed = new LinkedHashSet<Path>();
    var compositionChanged = false;
    var rescanRequired = false;
    var compositionFile = SourcePaths.configurationFilePath(state.getConfigurationSource(), state.getRoot());

    if (changedFiles == null) {
      for (var file : state.getMarkers().keySet()) {
        if (!state.isCurrent(file)) {
          changed.add(file);
        }
      }
      compositionChanged = changed.contains(compositionFile);
      // исчезнувшие с диска файлы: isCurrent == false → попадают в changed;
      // удаление подтверждается составом: владелец вне свежего состава
      // не перечитывается, владелец в составе — перечитывание завершится ошибкой
    } else {
      for (var path : changedFiles) {
        var normalized = path.toAbsolutePath().normalize();
        if (!normalized.startsWith(state.getRoot())) {
          errors.add(new UpdateReport.Error(path, null,
            "Путь вне корня контейнера: " + path));
          continue;
        }
        if (normalized.equals(compositionFile)) {
          changed.add(normalized);
          compositionChanged = true;
        } else if (state.ownerOf(normalized).isPresent()) {
          changed.add(normalized);
        } else {
          rescanRequired = true; // неизвестный путь — полное перечитывание
        }
      }
    }
    return new DetectResult(changed, compositionChanged, rescanRequired, errors);
  }

  /**
   * Фаза подготовки: перечитывание затронутых объектов целиком.
   * <p>
   * Чтение идёт с диска в новые экземпляры — модель не мутируется: подмена
   * экземпляров в контейнере относится к фазе применения. Ошибка перечитывания
   * (битый XML или объект не найден — {@code MDOReader.read} возвращает
   * {@code null}) не прерывает цикл и не бросается наружу: объект исключается
   * из результата (в изменениях останется со старым экземпляром), а в список
   * ошибок добавляется {@link UpdateReport.Error}.
   */
  ReloadResult reload(Path root, Set<String> fullNames, MDCReadSettings settings) {
    var reloaded = new HashMap<String, Object>();
    var errors = new ArrayList<UpdateReport.Error>();
    for (var fullName : fullNames) {
      var obj = MDOReader.read(root, fullName, settings);
      if (obj instanceof MD md) {
        reloaded.put(fullName, md);
      } else {
        errors.add(new UpdateReport.Error(null, refOf(fullName),
          "Не удалось перечитать объект: " + fullName));
      }
    }
    return new ReloadResult(reloaded, errors);
  }

  /**
   * Фаза delta: порядок берётся из свежего чтения, идентичность сохраняется.
   * <p>
   * Обход свежего порядка: перечитанный объект → {@code RELOADED} (новый экземпляр
   * на своей позиции, старый становится недостижимым, но НЕ считается удалённым);
   * неизменённый → переиспользование существующего экземпляра (идентичность
   * сохраняется); новый → чтение через {@code MDOReader.read} ({@code CREATED},
   * ошибка → объект пропускается и добавляется Error); старые экземпляры,
   * отсутствующие в свежем порядке → {@code DELETED}. Переименование представлено
   * парой {@code DELETED}(старая ссылка) + {@code CREATED}(новая ссылка) без
   * перепривязки зависимых объектов. Фаза не мутирует модель: подмена экземпляров
   * в контейнере относится к фазе применения.
   */
  DeltaResult delta(MDClass container, List<String> freshOrder,
                    Map<String, Object> reloaded, Path root, MDCReadSettings settings) {
    var errors = new ArrayList<UpdateReport.Error>();
    var oldChildren = new HashMap<String, MD>();
    for (var child : container.getChildren()) {
      oldChildren.put(child.getMdoReference().getMdoRef(ScriptVariant.ENGLISH), child);
    }
    var freshObjects = new LinkedHashMap<String, MD>();
    var deltaChanges = new ArrayList<UpdateReport.Change>();
    for (var fullName : freshOrder) {
      var reloadedObj = reloaded.get(fullName);
      if (reloadedObj != null) {
        var md = (MD) reloadedObj;
        freshObjects.put(fullName, md);
        deltaChanges.add(new UpdateReport.Change(
          md.getMdoReference(), UpdateReport.Kind.RELOADED));
        continue;
      }
      var old = oldChildren.get(fullName);
      if (old != null) {
        freshObjects.put(fullName, old); // идентичность неизменённых сохраняется
        continue;
      }
      // новый объект — читается в фазе подготовки; ошибка → объект пропускается
      var created = MDOReader.read(root, fullName, settings);
      if (created instanceof MD md) {
        freshObjects.put(fullName, md);
        deltaChanges.add(new UpdateReport.Change(
          md.getMdoReference(), UpdateReport.Kind.CREATED));
      } else {
        errors.add(new UpdateReport.Error(null, refOf(fullName),
          "Не удалось прочитать новый объект: " + fullName));
      }
    }
    // удалённые: старые экземпляры, отсутствующие в свежем порядке
    for (var entry : oldChildren.entrySet()) {
      if (!freshObjects.containsKey(entry.getKey())) {
        deltaChanges.add(new UpdateReport.Change(
          entry.getValue().getMdoReference(), UpdateReport.Kind.DELETED));
      }
    }
    return new DeltaResult(freshObjects, deltaChanges, errors);
  }

  /**
   * Точка входа дефолтной реализации {@code CF.update()}: маршрутизирует
   * дельта-конвейер по типу контейнера. Контейнеры с иной семантикой обновления
   * переопределяют метод и до этой точки входа не доходят.
   *
   * @param container    контейнер модели
   * @param changedFiles изменённые файлы исходников; {@code null} — сверка маркеров
   */
  static UpdateReport run(CF container, @Nullable Collection<Path> changedFiles) {
    if (container instanceof Configuration configuration) {
      return run(configuration, changedFiles);
    }
    if (container instanceof ConfigurationExtension configurationExtension) {
      return run(configurationExtension, changedFiles);
    }
    throw new IllegalStateException(
      "Контейнер " + container.getClass().getSimpleName()
        + " не поддерживает дефолтный update(): нужна собственная реализация");
  }

  /**
   * Точка входа обновления по явному списку изменённых файлов.
   *
   * @param container    контейнер модели (обновляется на месте, идентичность сохраняется)
   * @param changedFiles изменённые файлы исходников; {@code null} — сверка маркеров
   */
  static UpdateReport run(Configuration container, @Nullable Collection<Path> changedFiles) {
    return runCore(container, changedFiles,
      container::getSourceState,
      container::setSourceState,
      container::replaceChildren,
      container::invalidateCaches);
  }

  /**
   * Точка входа обновления по явному списку изменённых файлов.
   *
   * @param container    контейнер модели (обновляется на месте, идентичность сохраняется)
   * @param changedFiles изменённые файлы исходников; {@code null} — сверка маркеров
   */
  static UpdateReport run(ConfigurationExtension container, @Nullable Collection<Path> changedFiles) {
    return runCore(container, changedFiles,
      container::getSourceState,
      container::setSourceState,
      container::replaceChildren,
      container::invalidateCaches);
  }

  /**
   * Принудительное обновление контейнера конфигурации/расширения в обход детекта
   * по маркерам: всё дерево исходников считается изменённым. Общее тело для
   * {@code Configuration.forceUpdate()} и {@code ConfigurationExtension.forceUpdate()}.
   *
   * @param state        зафиксированные метаданные чтения контейнера; {@code null} —
   *                     ошибка в отчёте без мутаций
   * @param containerRef ссылка на контейнер (для ошибки при отсутствии метаданных)
   * @param updater      применение изменений по списку всех файлов дерева исходников
   * @return отчёт об обновлении
   */
  static UpdateReport forceUpdate(
    @Nullable SourceState state,
    MdoReference containerRef,
    Function<Collection<Path>, UpdateReport> updater
  ) {
    if (state == null) {
      return noSourceState(containerRef);
    }
    var allFiles = SourceState.capture(state.getRoot(), state.getReadSettings()).getMarkers().keySet();
    return updater.apply(allFiles);
  }

  /**
   * Обновление контейнера внешнего источника ({@code ExternalReport} /
   * {@code ExternalDataProcessor}).
   * <p>
   * Контейнер перечитывается ЦЕЛИКОМ при любом изменении
   * своего дерева исходников — изменения отдельных объектов не выделяются
   * (внешний источник — небольшой файл описания + дочерние объекты).
   * <p>
   * {@code changedFiles == null} (вход {@code update()}): детект сравнением
   * карт маркеров свежего обхода дерева с зафиксированной при чтении —
   * изменённые, исчезнувшие и добавленные файлы дают расхождение.
   * {@code changedFiles != null} (вход {@code update(paths)}): список
   * доверяется вызывающей стороне — любой путь под корнем влечёт перечитывание,
   * путь вне корня даёт ошибку в отчёте.
   * <p>
   * Перечитывание: путь к файлу описания восстанавливается по корню
   * ({@link #findMdoPath}), чтение идёт в новый объект — контейнер не
   * мутируется. Неудача чтения даёт ошибку в отчёте, контейнер остаётся
   * нетронутым. При успехе: данные копируются в контейнер, кэши инвалидируются,
   * маркеры заменяются свежим обходом дерева.
   *
   * @param container         контейнер внешнего источника (обновляется на месте, идентичность сохраняется)
   * @param changedFiles      явный список изменённых файлов; {@code null} — детект по маркерам
   * @param stateGetter       чтение SourceState контейнера
   * @param stateSetter       запись SourceState контейнера
   * @param cacheInvalidator  инвалидация кэшей контейнера
   * @param reader            чтение файла описания: результат {@code null} — неудача чтения
   * @param copier            копирование данных из свежего объекта в контейнер: (этот, свежий)
   */
  static UpdateReport runExternalSource(
    ExternalSource container,
    @Nullable Collection<Path> changedFiles,
    Supplier<SourceState> stateGetter,
    Consumer<SourceState> stateSetter,
    Runnable cacheInvalidator,
    BiFunction<Path, MDCReadSettings, ExternalSource> reader,
    BiConsumer<ExternalSource, ExternalSource> copier
  ) {
    var state = stateGetter.get();
    if (state == null) {
      return noSourceState(container.getMdoReference());
    }
    var errors = new ArrayList<UpdateReport.Error>();
    var root = state.getRoot();

    // ФАЗА DETECT (модель не меняется)
    SourceState freshState;
    if (changedFiles == null) {
      // сверка карт маркеров: изменённый/исчезнувший файл расходится по mtime+size,
      // добавленный — присутствует только в свежей карте
      freshState = SourceState.capture(root, state.getReadSettings());
      if (freshState.getMarkers().equals(state.getMarkers())) {
        return UpdateReport.of(List.of(), List.of());
      }
    } else {
      var touched = false;
      for (var path : changedFiles) {
        var normalized = path.toAbsolutePath().normalize();
        if (!normalized.startsWith(root)) {
          errors.add(new UpdateReport.Error(path, null,
            "Путь вне корня контейнера: " + path));
        } else {
          touched = true; // любой тронутый путь в дереве — полное перечитывание контейнера
        }
      }
      if (!touched) {
        return UpdateReport.of(List.of(), List.copyOf(errors));
      }
      freshState = SourceState.capture(root, state.getReadSettings());
    }

    // ФАЗА ПОДГОТОВКИ (модель не меняется): файл описания + полное перечитывание
    var mdoPath = findMdoPath(root, container);
    if (mdoPath == null) {
      errors.add(new UpdateReport.Error(null, container.getMdoReference(),
        "Файл описания внешнего источника не найден в корне: " + root));
      return UpdateReport.of(List.of(), List.copyOf(errors));
    }
    ExternalSource fresh;
    try {
      fresh = reader.apply(mdoPath, state.getReadSettings());
    } catch (RuntimeException e) {
      fresh = null; // ридеры обычно не бросают (EMPTY при неудаче), но страховка есть
    }
    if (fresh == null) {
      errors.add(new UpdateReport.Error(mdoPath, container.getMdoReference(),
        "Не удалось перечитать внешний источник: " + mdoPath));
      return UpdateReport.of(List.of(), List.copyOf(errors)); // контейнер нетронут
    }

    // ФАЗА ПРИМЕНЕНИЯ: копирование только при успехе чтения — единственный
    // источник ошибок происходит ДО мутаций, поэлементное копирование не падает
    copier.accept(container, fresh);
    cacheInvalidator.run();
    stateSetter.accept(freshState);
    return UpdateReport.of(
      List.of(new UpdateReport.Change(fresh.getMdoReference(), UpdateReport.Kind.RELOADED)),
      List.copyOf(errors));
  }

  /**
   * Восстановление пути к файлу описания внешнего источника.
   * <p>
   * Корень контейнера внешнего источника — родительский каталог файла описания
   * (фиксируется при чтении контейнера: {@code MDClasses.captureSourceState}):
   * Конфигуратор —
   * {@code <root>/<Имя>.xml} (дерево объекта — подкаталог {@code <root>/<Имя>}),
   * EDT — {@code <root>/<Имя>.mdo} (дерево объекта — подкаталоги внутри root).
   * В обоих раскладах файл описания лежит ПРЯМО в корне и является единственным
   * файлом {@code .xml}/{@code .mdo} непосредственно в нём.
   * Если таких файлов несколько: приоритет у файла с именем контейнера,
   * затем — у расширения, соответствующего формату исходников контейнера.
   *
   * @param root      корень дерева исходников контейнера
   * @param container контейнер внешнего источника
   * @return путь к файлу описания или {@code null} — не найден
   */
  @Nullable
  private static Path findMdoPath(Path root, ExternalSource container) {
    var candidates = new ArrayList<Path>();
    try (var files = Files.list(root)) {
      files.filter(Files::isRegularFile)
        .filter(file -> {
          var extension = FilenameUtils.getExtension(file.getFileName().toString());
          return "xml".equals(extension) || "mdo".equals(extension);
        })
        .sorted()
        .forEach(candidates::add);
    } catch (IOException e) {
      return null;
    }
    if (candidates.size() == 1) {
      return candidates.getFirst();
    }
    if (candidates.isEmpty()) {
      return null;
    }
    return candidates.stream()
      .filter(file -> container.getName()
        .equals(FilenameUtils.getBaseName(file.getFileName().toString())))
      .findFirst()
      .orElseGet(() -> {
        var expectedExtension =
          container.getConfigurationSource() == ConfigurationSource.EDT ? "mdo" : "xml";
        return candidates.stream()
          .filter(file -> expectedExtension
            .equals(FilenameUtils.getExtension(file.getFileName().toString())))
          .findFirst()
          .orElse(null);
      });
  }

  /**
   * Общий конвейер обновления контейнера модели ({@code Configuration} или
   * {@code ConfigurationExtension}): detect → подготовка → reload → delta →
   * применение → инвалидация кэшей → маркеры SourceState.
   * <p>
   * Отсутствие файла конфигурации — критическая ошибка с ранним выходом до
   * мутаций (модель нетронута): без файла состав пустеет, и применение
   * разрушило бы контейнер (все объекты DELETED, заголовок стёрт).
   * <p>
   * Операции уровня пакета контейнера ({@code getSourceState}, {@code setSourceState},
   * {@code replaceChildren}, {@code invalidateCaches}) передаются функциями из оверлоадов
   * {@code run}: публичный API контейнеров не меняется. Подмена заголовка при смене
   * файла конфигурации — выбор реализации по типу контейнера
   * ({@code copyHeaderFrom} у контейнеров с разным типом параметра).
   */
  private static UpdateReport runCore(
    MDClass container,
    @Nullable Collection<Path> changedFiles,
    Supplier<SourceState> sourceStateGetter,
    Consumer<SourceState> sourceStateSetter,
    BiConsumer<List<MD>, Map<MDOType, List<MD>>> childrenReplacer,
    Runnable cacheInvalidator) {
    var state = sourceStateGetter.get();
    if (state == null) {
      return noSourceState(container.getMdoReference());
    }
    var errors = new ArrayList<UpdateReport.Error>();

    // ФАЗА DETECT (модель не меняется)
    var detect = detect(changedFiles, state);
    errors.addAll(detect.errors());
    var hasWork = !detect.changedFiles().isEmpty()
      || detect.compositionChanged() || detect.rescanRequired();
    if (!hasWork) {
      return UpdateReport.of(List.of(), List.copyOf(errors));
    }

    // ФАЗА ПОДГОТОВКИ (модель не меняется)
    var root = state.getRoot();
    // Файл конфигурации обязан присутствовать: без него состав пустеет, и
    // обновление молча разрушает модель (все объекты DELETED, заголовок стирается).
    // Путь вычисляется по формату из SourceState (зафиксирован при чтении), а не
    // детектируется заново по наличию файлов на диске. Отсутствие файла —
    // критическая ошибка: ранний выход до мутаций, модель нетронута
    var compositionFile = SourcePaths.configurationFilePath(state.getConfigurationSource(), root);
    if (!Files.isRegularFile(compositionFile)) {
      errors.add(new UpdateReport.Error(compositionFile, null,
        "Файл конфигурации отсутствует: " + compositionFile));
      return UpdateReport.of(List.of(), List.copyOf(errors));
    }
    // Изменился состав (объект добавлен/удалён/переименован): перехватить всё
    // дерево заново — новым и переименованным файлам нужны маркеры и маппинг
    // «файл → владелец», иначе следующий update() пропустит их изменения:
    // детект перебирает только известные маркеры, а replaceMarkers маппинг
    // владельцев не обновляет
    var freshState = (detect.rescanRequired() || detect.compositionChanged())
      ? SourceState.capture(root, state.getReadSettings())
      : state;
    var composition = CompositionReader.of(root);
    // свежий состав файла конфигурации: freshOrder — порядок источника (для delta
    // и применения), freshNames — то же в виде множества (для фильтрации владельцев)
    var freshOrder = composition.compositionFullNames();
    var freshNames = new LinkedHashSet<>(freshOrder);

    // свежие экземпляры затронутых объектов (перечитывание целиком):
    // используется тестируемый reload(); семантика ошибок — объект исключается
    // из изменений, Error попадает в отчёт.
    // Владельцев, которых НЕТ в свежем составе (переименование или удаление
    // объекта: файл вышел из состава файла конфигурации), не перечитываем —
    // объект и так станет DELETED, ошибка перечитывания была бы ложной
    var fullNames = new LinkedHashSet<String>();
    for (var file : detect.changedFiles()) {
      var ownerOpt = freshState.ownerOf(file);
      if (ownerOpt.isEmpty()) {
        continue; // файл конфигурации или служебный файл — обрабатывается отдельно
      }
      var fullName = ownerOpt.get().getMdoRef(ScriptVariant.ENGLISH);
      if (fullName.equals(container.getMdoReference().getMdoRef(ScriptVariant.ENGLISH))) {
        continue; // контейнер — заголовок обрабатывается ниже
      }
      if (!freshNames.contains(fullName)) {
        continue; // владельца нет в свежем составе — перечитывать нечего
      }
      fullNames.add(fullName);
    }
    var reload = reload(root, fullNames, state.getReadSettings());
    errors.addAll(reload.errors());

    // ФАЗА DELTA: порядок из свежего чтения; переиспользование/перечитывание/создание/удаление
    var delta = delta(container, freshOrder, reload.reloaded(), root, state.getReadSettings());
    errors.addAll(delta.errors());

    // ФАЗА ПРИМЕНЕНИЯ (чистые операции в памяти, атомарна).
    // Мутабельная копия изменений — для RELOADED контейнера при смене файла конфигурации
    var deltaChanges = new ArrayList<>(delta.changes());
    // 1. Заголовок контейнера при изменении файла конфигурации
    if (detect.compositionChanged()) {
      var freshContainer = MDOReader.readConfiguration(root, state.getReadSettings());
      if (container instanceof Configuration cfg && freshContainer instanceof Configuration freshCfg) {
        cfg.copyHeaderFrom(freshCfg); // package-метод: скаляры через сеттеры
        deltaChanges.add(new UpdateReport.Change(
          freshCfg.getMdoReference(), UpdateReport.Kind.RELOADED));
      } else if (container instanceof ConfigurationExtension ext
        && freshContainer instanceof ConfigurationExtension freshExt) {
        ext.copyHeaderFrom(freshExt); // package-метод: скаляры через сеттеры
        deltaChanges.add(new UpdateReport.Change(
          freshExt.getMdoReference(), UpdateReport.Kind.RELOADED));
      } else {
        errors.add(new UpdateReport.Error(compositionFile, null,
          "Не удалось перечитать заголовок контейнера: " + compositionFile));
      }
    }
    // 2. Дети: плоский список в свежем порядке + группировка по типу, подмена списков по типам
    var freshChildren = new ArrayList<MD>();
    var byType = new LinkedHashMap<MDOType, List<MD>>();
    for (var fullName : freshOrder) {
      var obj = delta.freshObjects().get(fullName);
      if (obj != null) {
        freshChildren.add(obj);
        byType.computeIfAbsent(obj.getMdoType(), t -> new ArrayList<>()).add(obj);
      }
    }
    childrenReplacer.accept(freshChildren, byType); // списки по типам + children в свежем порядке
    // 3. Инвалидация managed-кэшей + маркеры SourceState
    cacheInvalidator.run();
    var touched = new LinkedHashSet<>(detect.changedFiles());
    touched.add(compositionFile);
    if (detect.rescanRequired()) {
      touched.addAll(freshState.getMarkers().keySet()); // полное перечитывание обновило все маркеры
    }
    sourceStateSetter.accept(freshState.replaceMarkers(touched));
    return UpdateReport.of(deltaChanges, List.copyOf(errors));
  }

  /**
   * Отчёт с единственной ошибкой: контейнер не читался с диска, обновление невозможно
   */
  private static UpdateReport noSourceState(MdoReference containerRef) {
    return UpdateReport.of(List.of(), List.of(new UpdateReport.Error(
      null, containerRef,
      "Контейнер не читался с диска (SourceState отсутствует) — обновление невозможно")));
  }

  /**
   * MdoReference из полного имени «Type.Имя» (как в ридерах: fromValue по префиксу)
   */
  private static MdoReference refOf(String fullName) {
    var dot = fullName.indexOf('.');
    if (dot < 0) {
      return MdoReference.EMPTY;
    }
    var typeOpt = MDOType.fromValue(fullName.substring(0, dot));
    return typeOpt.isPresent()
      ? MdoReference.create(typeOpt.get(), fullName.substring(dot + 1))
      : MdoReference.EMPTY;
  }

  /**
   * Результат фазы detect.
   *
   * @param changedFiles изменённые файлы исходников: для {@code update()} —
   *                      разошедшиеся с маркерами (включая исчезнувшие с диска);
   *                      для {@code update(paths)} — доверенный список без путей с ошибками
   * @param compositionChanged изменён ли файл конфигурации
   * @param rescanRequired нужно ли полное перечитывание дерева исходников
   *                        (в доверенном списке есть путь вне маппинга состава)
   * @param errors ошибки detect-фазы (например, путь вне корня контейнера)
   */
  record DetectResult(
    Set<Path> changedFiles,
    boolean compositionChanged,
    boolean rescanRequired,
    List<UpdateReport.Error> errors
  ) {
  }

  /**
   * Результат фазы подготовки.
   *
   * @param reloaded свежие экземпляры затронутых объектов (fullName → экземпляр)
   * @param errors ошибки перечитывания (битый XML, объект не найден);
   *               объект с ошибкой исключён из {@code reloaded}
   */
  record ReloadResult(
    Map<String, Object> reloaded,
    List<UpdateReport.Error> errors
  ) {
  }

  /**
   * Результат фазы delta.
   *
   * @param freshObjects свежий набор объектов в порядке источника (fullName → экземпляр)
   * @param changes записи изменений (CREATED/RELOADED/DELETED)
   * @param errors ошибки чтения новых объектов
   */
  record DeltaResult(
    Map<String, MD> freshObjects,
    List<UpdateReport.Change> changes,
    List<UpdateReport.Error> errors
  ) {
  }
}
