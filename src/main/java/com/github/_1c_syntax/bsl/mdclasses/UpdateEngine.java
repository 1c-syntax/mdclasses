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
import com.github._1c_syntax.bsl.mdo.MD;
import com.github._1c_syntax.bsl.reader.MDOReader;
import com.github._1c_syntax.bsl.reader.SourcePaths;
import com.github._1c_syntax.bsl.types.ConfigurationSource;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import com.github._1c_syntax.bsl.types.ScriptVariant;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
@Slf4j
@UtilityClass
class UpdateEngine {

  /**
   * Фаза detect.
   * <p>
   * {@code changedFiles == null} (вход {@code update()}): сверка маркеров всех
   * файлов из SourceState + обход дерева исходников: добавленные после снимка
   * файлы маркеров не имеют и в сверке не участвуют — обход дерева обнаруживает
   * их; изменённый файл конфигурации помечает {@code compositionChanged}.
   * <p>
   * {@code changedFiles != null} (вход {@code update(paths)}): список доверяется
   * вызывающей стороне, маркеры не сверяются; крайние случаи:
   * путь вне корня → ошибка (объект не затрагивается); путь не в маппинге и не
   * файл конфигурации → {@code rescanRequired} и сохранение пути в {@code changed}
   * (владелец резолвится по свежему составу в фазе подготовки).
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
      // обход дерева: добавленные файлы (нет ни одного маркера) — кандидаты
      // на обновление; владелец резолвится по свежему составу в фазе подготовки.
      // Недоступные каталоги пропускаются — согласие с поведением SourceState.capture
      try {
        Files.walkFileTree(state.getRoot(), new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
            if (!state.getMarkers().containsKey(file)) {
              changed.add(file);
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFileFailed(Path file, IOException exc) {
            return FileVisitResult.CONTINUE;
          }
        });
      } catch (IOException e) {
        // обход не удался: консервативно опираемся на захваченные маркеры
        LOGGER.warn("Не удалось обойти дерево исходников при детекте: {}", state.getRoot(), e);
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
          // неизвестный путь (например, новый модуль, не захваченный при чтении):
          // путь сохраняется в changed — владелец резолвится по свежему составу
          // в фазе подготовки; файлы вне состава остаются игнорируемыми
          changed.add(normalized);
          rescanRequired = true;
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
   * ошибок добавляется {@link UpdateReport.Error}. Полные имена с ошибками
   * возвращаются в {@code failedNames}: их файлы сохраняют прежние маркеры
   * (подвешенное состояние) — данные не применены, публикация свежего маркера
   * поглотила бы изменение
   */
  ReloadResult reload(Path root, Set<String> fullNames, MDCReadSettings settings) {
    var reloaded = new HashMap<String, Object>();
    var errors = new ArrayList<UpdateReport.Error>();
    var failedNames = new LinkedHashSet<String>();
    for (var fullName : fullNames) {
      var obj = MDOReader.read(root, fullName, settings);
      if (obj instanceof MD md) {
        reloaded.put(fullName, md);
      } else {
        errors.add(new UpdateReport.Error(null, refOf(fullName),
          "Не удалось перечитать объект: " + fullName));
        failedNames.add(fullName);
      }
    }
    return new ReloadResult(reloaded, errors, failedNames);
  }

  /**
   * Фаза delta: порядок берётся из свежего чтения, идентичность сохраняется.
   * <p>
   * Обход свежего порядка: перечитанный объект → {@code RELOADED}, если объект
   * есть в старом составе (новый экземпляр на своей позиции, старый становится
   * недостижимым, но НЕ считается удалённым), либо {@code CREATED}, если файл
   * объекта новый (обнаружен обходом дерева — данные перечитаны в фазе
   * подготовки); неизменённый → переиспользование существующего экземпляра
   * (идентичность сохраняется); новый без перечитывания → чтение через
   * {@code MDOReader.read} ({@code CREATED}, ошибка → объект пропускается
   * и добавляется Error); старые экземпляры, отсутствующие в свежем порядке
   * → {@code DELETED}. Переименование представлено парой {@code DELETED}(старая
   * ссылка) + {@code CREATED}(новая ссылка) без перепривязки зависимых объектов.
   * Встроенные языки EDT (отдельного дескриптора не имеют) standalone-чтению
   * не подвергаются: имена новых языков откладываются
   * ({@code pendingInlineLanguages}) до обновления данными свежего контейнера
   * (перечитывание заголовка). Для форматов с отдельными дескрипторами языков
   * (Конфигуратор) чтение сохраняется.
   * Фаза не мутирует модель: подмена экземпляров в контейнере относится
   * к фазе применения.
   */
  DeltaResult delta(MDClass container, List<String> freshOrder,
                    Map<String, Object> reloaded, Path root,
                    ConfigurationSource configurationSource, MDCReadSettings settings) {
    var errors = new ArrayList<UpdateReport.Error>();
    var failedNames = new LinkedHashSet<String>();
    var pendingInlineLanguages = new ArrayList<String>();
    var oldChildren = new HashMap<String, MD>();
    for (var child : container.getChildren()) {
      oldChildren.put(child.getMdoReference().getMdoRef(ScriptVariant.ENGLISH), child);
    }
    var freshObjects = new LinkedHashMap<String, MD>();
    var deltaChanges = new ArrayList<UpdateReport.Change>();
    for (var fullName : freshOrder) {
      var reloadedObj = reloaded.get(fullName);
      var old = oldChildren.get(fullName);
      if (reloadedObj != null) {
        var md = (MD) reloadedObj;
        freshObjects.put(fullName, md);
        // вид изменения — по наличию объекта в старом составе: перечитанный
        // файл нового объекта (обнаружен обходом дерева) — CREATED, а не RELOADED
        deltaChanges.add(new UpdateReport.Change(
          md.getMdoReference(),
          old != null ? UpdateReport.Kind.RELOADED : UpdateReport.Kind.CREATED));
        continue;
      }
      if (old != null) {
        freshObjects.put(fullName, old); // идентичность неизменённых сохраняется
        continue;
      }
      // новый объект — читается в фазе подготовки; ошибка → объект пропускается
      if (isInlineEdtLanguage(configurationSource, fullName)) {
        // у встроенного языка EDT отдельного дескриптора нет: standalone-чтение
        // завершилось бы ошибкой — имя откладывается до обновления данными
        // свежего контейнера (фаза перечитывания заголовка)
        pendingInlineLanguages.add(fullName);
        continue;
      }
      var created = MDOReader.read(root, fullName, settings);
      if (created instanceof MD md) {
        freshObjects.put(fullName, md);
        deltaChanges.add(new UpdateReport.Change(
          md.getMdoReference(), UpdateReport.Kind.CREATED));
      } else {
        errors.add(new UpdateReport.Error(null, refOf(fullName),
          "Не удалось прочитать новый объект: " + fullName));
        failedNames.add(fullName);
      }
    }
    // удалённые: старые экземпляры, отсутствующие в свежем порядке
    for (var entry : oldChildren.entrySet()) {
      if (!freshObjects.containsKey(entry.getKey())) {
        deltaChanges.add(new UpdateReport.Change(
          entry.getValue().getMdoReference(), UpdateReport.Kind.DELETED));
      }
    }
    return new DeltaResult(freshObjects, deltaChanges, errors, failedNames, pendingInlineLanguages);
  }

  /**
   * Встроенный язык EDT: в формате EDT языки хранятся в узле {@code <languages>}
   * файла конфигурации и отдельного дескриптора не имеют (в отличие от
   * Конфигуратора, где у языка есть свой файл)
   */
  private static boolean isInlineEdtLanguage(ConfigurationSource configurationSource, String fullName) {
    if (configurationSource != ConfigurationSource.EDT) {
      return false;
    }
    var dot = fullName.indexOf('.');
    if (dot < 0) {
      return false;
    }
    var typeOpt = MDOType.fromValue(fullName.substring(0, dot));
    return typeOpt.isPresent() && typeOpt.get() == MDOType.LANGUAGE;
  }

  /**
   * Встроенные языки (EDT: узел {@code <languages>} в файле конфигурации) не имеют
   * отдельного файла исходников: перечитывание затронутых объектов свежего
   * экземпляра языка не даёт, и дельта-фаза переиспользует старый объект —
   * данные языка переживают изменение файла. Свежее чтение контейнера (подмена
   * заголовка) содержит свежие данные: для языка с изменившимися данными старый
   * экземпляр заменяется свежим и репортится RELOADED; неизменённый язык
   * сохраняет идентичность.
   * Дополнительно разрешает отложенные имена новых встроенных языков
   * (дельта-фаза): данные берутся из свежего списка языков — новый язык
   * добавляется в свежие объекты и репортится CREATED; имя, не найденное
   * в свежем списке, репортится ошибкой (молча потерять язык недопустимо).
   *
   * @param freshLanguages языки свежепрочитанного контейнера
   * @param delta          результат дельты (карта свежих объектов — мутабельна)
   * @param container      старый контейнер
   * @return изменения для отчёта, ошибки и неудавшиеся имена по встроенным языкам
   */
  private static InlineLanguageRefresh refreshInlineLanguages(
    List<Language> freshLanguages, DeltaResult delta, MDClass container) {
    var changes = new ArrayList<UpdateReport.Change>();
    var errors = new ArrayList<UpdateReport.Error>();
    var failedNames = new LinkedHashSet<String>();
    var oldChildren = new HashMap<String, MD>();
    for (var child : container.getChildren()) {
      oldChildren.put(child.getMdoReference().getMdoRef(ScriptVariant.ENGLISH), child);
    }
    for (var freshLanguage : freshLanguages) {
      var fullName = freshLanguage.getMdoReference().getMdoRef(ScriptVariant.ENGLISH);
      var old = oldChildren.get(fullName);
      // заменяется только переиспользованный старый экземпляр: перечитанный
      // или созданный объект уже содержит свежие данные
      if (old instanceof Language oldLanguage && delta.freshObjects().get(fullName) == old
        && !isLanguageDataEqual(oldLanguage, freshLanguage)) {
        delta.freshObjects().put(fullName, freshLanguage);
        // заменённый язык репортится RELOADED: его данные изменились, при этом
        // своего файла исходников для перечитывания у языка нет
        changes.add(new UpdateReport.Change(
          freshLanguage.getMdoReference(), UpdateReport.Kind.RELOADED));
      }
    }
    for (var pendingName : delta.pendingInlineLanguages()) {
      var freshLanguage = findLanguage(freshLanguages, pendingName);
      if (freshLanguage != null) {
        delta.freshObjects().put(pendingName, freshLanguage);
        changes.add(new UpdateReport.Change(
          freshLanguage.getMdoReference(), UpdateReport.Kind.CREATED));
      } else {
        errors.add(new UpdateReport.Error(null, refOf(pendingName),
          "Не удалось прочитать новый объект: " + pendingName));
        failedNames.add(pendingName);
      }
    }
    return new InlineLanguageRefresh(changes, errors, failedNames);
  }

  /**
   * Язык по полному имени «Type.Имя» из списка языков
   */
  private static @Nullable Language findLanguage(List<Language> languages, String fullName) {
    for (var language : languages) {
      if (language.getMdoReference().getMdoRef(ScriptVariant.ENGLISH).equals(fullName)) {
        return language;
      }
    }
    return null;
  }

  /**
   * Равенство данных языка по ЯВНЫМ полям: {@link Language#equals} учитывает
   * только name и uuid — смена, например, одного languageCode осталась бы
   * «равенством», и старый экземпляр пережил бы изменение файла
   */
  private static boolean isLanguageDataEqual(Language oldLanguage, Language freshLanguage) {
    return oldLanguage.equals(freshLanguage)
      && Objects.equals(oldLanguage.getMdoReference(), freshLanguage.getMdoReference())
      && oldLanguage.getObjectBelonging() == freshLanguage.getObjectBelonging()
      && Objects.equals(oldLanguage.getComment(), freshLanguage.getComment())
      && Objects.equals(oldLanguage.getSynonym(), freshLanguage.getSynonym())
      && oldLanguage.getSupportVariant() == freshLanguage.getSupportVariant()
      && Objects.equals(oldLanguage.getLanguageCode(), freshLanguage.getLanguageCode());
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
   * <p>
   * Наличие файла конфигурации проверяется ДО делегирования обновлению: при
   * пустом дереве исходников обновлению нечего делать и оно завершилось бы
   * no-work-выходом с пустым отчётом, скрыв отсутствующий файл конфигурации.
   * Чтение состава при захвате дерева: битый файл конфигурации даёт ошибку
   * в отчёте, модель остаётся нетронутой. Множество файлов обновления —
   * объединение свежего обхода дерева и прежних маркеров: объект, исходники
   * которого исчезли целиком, также перечитывается (сбой репортится)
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
    var compositionFile = SourcePaths.configurationFilePath(
      state.getConfigurationSource(), state.getRoot());
    if (!Files.isRegularFile(compositionFile)) {
      return UpdateReport.of(List.of(), List.of(new UpdateReport.Error(
        compositionFile, null,
        "Файл конфигурации отсутствует: " + compositionFile)));
    }
    // Захват дерева читает состав: битый файл конфигурации не должен
    // пробрасывать исключение — возвращается ошибка в отчёте. Множество
    // файлов обновления — объединение свежего обхода дерева и прежних
    // маркеров: исчезнувшие с диска файлы (исчез исходники объекта ЦЕЛИКОМ,
    // запись состава сохранена) в свежем захвате отсутствуют — без
    // объединения объект был бы молча переиспользован без репорта сбоя
    final Set<Path> allFiles;
    try {
      allFiles = new LinkedHashSet<>(
        SourceState.capture(state.getRoot(), state.getReadSettings()).getMarkers().keySet());
      allFiles.addAll(state.getMarkers().keySet());
    } catch (RuntimeException e) {
      LOGGER.warn("Не удалось прочитать состав контейнера: {}", compositionFile, e);
      return UpdateReport.of(List.of(), List.of(new UpdateReport.Error(
        compositionFile, null,
        "Не удалось прочитать состав контейнера: " + compositionFile)));
    }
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
   * Сбой захвата дерева (битый файл рядом с дескриптором, недоступное дерево) —
   * ошибка в отчёте, контейнер нетронут: исключение не покидает обновление.
   * <p>
   * Перечитывание: путь к файлу описания берётся из SourceState — это путь,
   * использованный при начальном чтении контейнера: перечитывание идёт именно
   * по нему, выбор соседнего файла описания недопустим (перепривязка чужих
   * данных). Исчезновение файла описания — ошибка в отчёте, контейнер
   * остаётся нетронутым. Чтение идёт в новый объект — контейнер не
   * мутируется. При успехе: данные копируются в контейнер, кэши
   * инвалидируются, маркеры заменяются свежим обходом дерева.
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
    if (changedFiles != null) {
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
    }
    // Захват дерева читает состав через CompositionReader: сбой чтения
    // (битый файл рядом с дескриптором, недоступное дерево) не должен
    // пробрасывать исключение из обновления — ошибка в отчёте, контейнер
    // нетронут (согласие с конвейерным путём обновления контейнеров модели)
    SourceState freshState;
    try {
      freshState = SourceState.capture(root, state.getReadSettings());
    } catch (RuntimeException e) {
      LOGGER.warn("Не удалось прочитать дерево исходников контейнера: {}", root, e);
      errors.add(new UpdateReport.Error(root, container.getMdoReference(),
        "Не удалось прочитать дерево исходников контейнера: " + root));
      return UpdateReport.of(List.of(), List.copyOf(errors));
    }
    if (changedFiles == null && freshState.getMarkers().equals(state.getMarkers())) {
      // сверка карт маркеров: изменённый/исчезнувший файл расходится по mtime+size,
      // добавленный — присутствует только в свежей карте
      return UpdateReport.of(List.of(), List.of());
    }

    // ФАЗА ПОДГОТОВКИ (модель не меняется): перечитывание именно того файла
    // описания, что использовался при начальном чтении. Выбор соседа недопустим:
    // данные чужого источника не должны перепривязываться к этому экземпляру
    var mdoPath = state.getDescriptorPath();
    if (mdoPath == null) {
      errors.add(new UpdateReport.Error(null, container.getMdoReference(),
        "Путь файла описания внешнего источника не зафиксирован: " + root));
      return UpdateReport.of(List.of(), List.copyOf(errors));
    }
    if (!Files.isRegularFile(mdoPath)) {
      errors.add(new UpdateReport.Error(mdoPath, container.getMdoReference(),
        "Файл описания внешнего источника отсутствует: " + mdoPath));
      return UpdateReport.of(List.of(), List.copyOf(errors)); // контейнер нетронут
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
    // путь файла описания сохраняется в свежем состоянии: следующее обновление
    // перечитывает тот же файл описания
    stateSetter.accept(freshState.withDescriptorPath(mdoPath));
    return UpdateReport.of(
      List.of(new UpdateReport.Change(fresh.getMdoReference(), UpdateReport.Kind.RELOADED)),
      List.copyOf(errors));
  }

  /**
   * Общий конвейер обновления контейнера модели ({@code Configuration} или
   * {@code ConfigurationExtension}): detect → подготовка → reload → delta →
   * применение → инвалидация кэшей → маркеры SourceState.
   * <p>
   * Отсутствие файла конфигурации — критическая ошибка с ранним выходом до
   * мутаций (модель нетронута): без файла состав пустеет, и применение
   * разрушило бы контейнер (все объекты DELETED, заголовок стёрт).
   * Битый файл конфигурации (сбой чтения состава) — тоже критическая ошибка
   * с ранним выходом до мутаций: исключение не покидает обновление
   * <p>
   * Расхождение live-детекта формата исходников с зафиксированным при чтении
   * (загрязнение дерева файлами другого формата) — тоже критическая ошибка:
   * зафиксированный путь читал бы чужие файлы.
   * <p>
   * Операции уровня контейнера ({@code getSourceState}, {@code setSourceState},
   * {@code replaceChildren}, {@code invalidateCaches}) передаются функциями из
   * оверлоадов {@code run}: публичный API контейнеров не меняется. Подмена
   * заголовка при смене файла конфигурации или модулей контейнера — выбор
   * реализации по типу контейнера ({@code copyHeaderFrom} у контейнеров с
   * разным типом параметра).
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
    var root = state.getRoot();

    // ФАЗА DETECT (модель не меняется)
    var detect = detect(changedFiles, state);
    errors.addAll(detect.errors());
    var hasWork = !detect.changedFiles().isEmpty()
      || detect.compositionChanged() || detect.rescanRequired();
    if (!hasWork) {
      return UpdateReport.of(List.of(), List.copyOf(errors));
    }

    // ФАЗА ПОДГОТОВКИ (модель не меняется)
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
    // Формат исходников зафиксирован при чтении в SourceState: зафиксированный
    // путь вычисляет файл конфигурации и состав. Live-детект может разойтись
    // (загрязнение дерева файлами другого формата: live-детект отдаёт
    // предпочтение Designer) — тогда зафиксированный путь читал бы чужие
    // файлы. Расхождение — критическая ошибка, модель нетронута
    var liveSource = MDOReader.getConfigurationSourceByPath(root);
    if (liveSource != state.getConfigurationSource()) {
      return UpdateReport.of(List.of(), List.of(new UpdateReport.Error(root, null,
        "Формат исходников не совпадает с зафиксированным при чтении: "
          + "ожидается " + state.getConfigurationSource() + ", обнаружен " + liveSource)));
    }
    // Изменился состав (объект добавлен/удалён/переименован): перехватить всё
    // дерево заново — новым и переименованным файлам нужны маркеры и маппинг
    // «файл → владелец», иначе следующий update() пропустит их изменения:
    // детект перебирает только известные маркеры, а публикация маркеров
    // маппинг владельцев не обновляет. Изменённые пути без маркеров (файлы,
    // добавленные после снимка) — тоже: владелец резолвится по свежему составу
    var hasUntracked = detect.changedFiles().stream()
      .anyMatch(file -> !state.getMarkers().containsKey(file));
    // Чтение состава (захват дерева + свежий порядок) завершается ошибкой разбора
    // на битом файле конфигурации: исключение не должно покидать обновление —
    // возвращается ошибка в отчёте. Оба вызова выполняются ДО мутаций:
    // модель остаётся нетронутой
    final SourceState freshState;
    final List<String> freshOrder;
    try {
      freshState = (detect.rescanRequired() || detect.compositionChanged() || hasUntracked)
        ? SourceState.capture(root, state.getReadSettings())
        : state;
      // свежий состав файла конфигурации: freshOrder — порядок источника (для delta
      // и применения), freshNames — то же в виде множества (для фильтрации владельцев)
      freshOrder = CompositionReader.of(root).compositionFullNames();
    } catch (RuntimeException e) {
      LOGGER.warn("Не удалось прочитать состав контейнера: {}", compositionFile, e);
      errors.add(new UpdateReport.Error(compositionFile, null,
        "Не удалось прочитать состав контейнера: " + compositionFile));
      return UpdateReport.of(List.of(), List.copyOf(errors));
    }
    var freshNames = new LinkedHashSet<>(freshOrder);

    // свежие экземпляры затронутых объектов (перечитывание целиком):
    // используется тестируемый reload(); семантика ошибок — объект исключается
    // из изменений, Error попадает в отчёт.
    // Владельцев, которых НЕТ в свежем составе (переименование или удаление
    // объекта: файл вышел из состава файла конфигурации), не перечитываем —
    // объект и так станет DELETED, ошибка перечитывания была бы ложной.
    // Исчезнувшие с диска файлы отсутствуют в маппинге владельцев свежего
    // состояния (обход видит только существующие файлы) — резерв прежнего
    // маппинга; проверка freshNames сохранена: объект, намеренно удалённый
    // из состава, становится DELETED без ложной ошибки чтения
    var fullNames = new LinkedHashSet<String>();
    for (var file : detect.changedFiles()) {
      var ownerOpt = freshState.ownerOf(file);
      if (ownerOpt.isEmpty()) {
        ownerOpt = state.ownerOf(file);
      }
      if (ownerOpt.isEmpty()) {
        continue; // файл конфигурации или файл модуля контейнера — обрабатывается отдельно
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
    // имена с ошибками чтения: файлы сохраняют прежние маркеры (подвешенное состояние)
    var failedNames = new LinkedHashSet<>(reload.failedNames());

    // ФАЗА DELTA: порядок из свежего чтения; переиспользование/перечитывание/создание/удаление
    var delta = delta(container, freshOrder, reload.reloaded(), root,
      state.getConfigurationSource(), state.getReadSettings());
    errors.addAll(delta.errors());
    failedNames.addAll(delta.failedNames());

    // файлы, принадлежащие контейнеру (модули контейнера, входные файлы
    // состава автономного контента), не имеют владельца в маппинге состава:
    // их данные обновляются только перечитыванием конфигурации (подмена
    // заголовка переносит свежий список модулей и состав автономного контента)
    var containerOwnedFileChanged = detect.changedFiles().stream()
      .anyMatch(file -> isContainerOwnedFile(file, state.getConfigurationSource(), root));

    // ФАЗА ПРИМЕНЕНИЯ (чистые операции в памяти, атомарна).
    // Мутабельная копия изменений — для RELOADED контейнера при смене заголовка
    var deltaChanges = new ArrayList<>(delta.changes());
    // 1. Заголовок контейнера при изменении файла конфигурации или файлов
    // модулей контейнера; также при отложенных именах новых встроенных языков:
    // их данные берутся из свежего чтения контейнера (даже если путь файла
    // конфигурации не помечен изменённым — например, при обновлении по
    // явному списку без этого пути)
    var headerReloaded = false;
    if (detect.compositionChanged() || containerOwnedFileChanged
      || !delta.pendingInlineLanguages().isEmpty()) {
      var freshContainer = MDOReader.readConfiguration(root, state.getReadSettings());
      if (container instanceof Configuration cfg) {
        // несовпадение вида: отслеживаемый дескриптор заменён дескриптором
        // другого вида — публикация детей чужого состава под идентичностью
        // старого контейнера недопустима (гибрид): отказ с ранним выходом до
        // фазы публикации — модель нетронута, маркеры сохранены, повтор
        // обновления возможен
        if (freshContainer instanceof ConfigurationExtension) {
          errors.add(new UpdateReport.Error(compositionFile, null,
            "Файл конфигурации описывает контейнер другого типа: " + compositionFile));
          return UpdateReport.of(List.of(), List.copyOf(errors));
        }
        // сбой полного чтения возвращает сентинел Configuration.EMPTY:
        // копирование его пустого заголовка стёрло бы данные контейнера
        if (freshContainer instanceof Configuration freshCfg && freshContainer != Configuration.EMPTY) {
          cfg.copyHeaderFrom(freshCfg); // package-метод: скаляры через сеттеры
          var refreshed = refreshInlineLanguages(freshCfg.getLanguages(), delta, container);
          deltaChanges.add(new UpdateReport.Change(
            freshCfg.getMdoReference(), UpdateReport.Kind.RELOADED));
          deltaChanges.addAll(refreshed.changes());
          errors.addAll(refreshed.errors());
          failedNames.addAll(refreshed.failedNames());
          headerReloaded = true;
        } else {
          errors.add(new UpdateReport.Error(compositionFile, null,
            "Не удалось перечитать заголовок контейнера: " + compositionFile));
        }
      } else if (container instanceof ConfigurationExtension ext) {
        // несовпадение вида (обратное направление): дескриптор расширения
        // заменён дескриптором базовой конфигурации. Сбой чтения даёт
        // сентинел Configuration.EMPTY — он несовпадением вида не считается
        // (поведение прежнего отказа заголовка сохраняется)
        if (freshContainer instanceof Configuration && freshContainer != Configuration.EMPTY) {
          errors.add(new UpdateReport.Error(compositionFile, null,
            "Файл конфигурации описывает контейнер другого типа: " + compositionFile));
          return UpdateReport.of(List.of(), List.copyOf(errors));
        }
        if (freshContainer instanceof ConfigurationExtension freshExt) {
          ext.copyHeaderFrom(freshExt); // package-метод: скаляры через сеттеры
          var refreshed = refreshInlineLanguages(freshExt.getLanguages(), delta, container);
          deltaChanges.add(new UpdateReport.Change(
            freshExt.getMdoReference(), UpdateReport.Kind.RELOADED));
          deltaChanges.addAll(refreshed.changes());
          errors.addAll(refreshed.errors());
          failedNames.addAll(refreshed.failedNames());
          headerReloaded = true;
        } else {
          errors.add(new UpdateReport.Error(compositionFile, null,
            "Не удалось перечитать заголовок контейнера: " + compositionFile));
        }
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
    // 3. Инвалидация managed-кэшей
    cacheInvalidator.run();
    // 4. Маркеры: свежий маркер публикуется только для применённых данных;
    // файлы с упавшим перечитыванием сохраняют прежние маркеры
    // (подвешенное состояние) — публикация поглотила бы изменение
    var appliedNames = new LinkedHashSet<>(reload.reloaded().keySet());
    for (var change : delta.changes()) {
      if (change.kind() == UpdateReport.Kind.CREATED) {
        appliedNames.add(change.mdoReference().getMdoRef(ScriptVariant.ENGLISH));
      }
    }
    sourceStateSetter.accept(reconcileMarkers(state, freshState, detect, compositionFile,
      headerReloaded, failedNames, appliedNames, freshNames));
    return UpdateReport.of(deltaChanges, List.copyOf(errors));
  }

  /**
   * Новое состояние с сводными маркерами: свежий маркер публикуется только
   * для применённых данных. Правила:
   * <ul>
   *   <li>файлы уровня контейнера (файл конфигурации, файлы, принадлежащие
   *       контейнеру: модули и входные файлы состава автономного контента)
   *       — публикуются только после успешного перечитывания заголовка; если
   *       заголовок не перечитывался или перечитывание упало, прежний маркер
   *       сохранён (подвешенное состояние): публикация поглотила бы изменение;</li>
   *   <li>файл с успешно перечитанным или созданным владельцем — публикуется;</li>
   *   <li>файл с упавшим перечитыванием владельца — сохраняет прежний маркер
   *       (подвешенное состояние): публикация поглотила бы изменение;</li>
   *   <li>добавленный файл под переиспользованным владельцем — не публикуется
   *       (данные владельца не перечитывались);</li>
   *   <li>файл вне свежего состава — публикуется («увиден»: данные никого не
   *       потребляют);</li>
   *   <li>исчезнувший файл: подвешенное состояние (прежний маркер сохранён,
   *       следующий update() повторит попытку) сохраняется только при сбое
   *       перечитывания владельца в свежем составе; исчезновение, обработанное
   *       успешно перечитанным владельцем, маркера не требует — маркер
   *       удаляется (иначе следующий update() циклически репортил бы
   *       RELOADED владельца).</li>
   * </ul>
   * Для файлов с сохранёнными маркерами прежний владелец переносится
   * в новое состояние: свежий обход дерева не содержит записи об исчезнувшем
   * файле, и без переноса повтор не резолвит владельца и забудет сбой
   */
  private static SourceState reconcileMarkers(
    SourceState state,
    SourceState freshState,
    DetectResult detect,
    Path compositionFile,
    boolean headerReloaded,
    Set<String> failedNames,
    Set<String> appliedNames,
    Set<String> freshNames
  ) {
    var newMarkers = new HashMap<>(state.getMarkers());
    var universe = new LinkedHashSet<>(detect.changedFiles());
    universe.add(compositionFile);
    if (detect.rescanRequired()) {
      // полное перечитывание: обрабатывается всё свежее дерево — добавленным
      // файлам нужны маркеры (если их данные применены), исчезнувшим прежним
      // файлам — удаление
      universe.addAll(freshState.getMarkers().keySet());
      universe.addAll(state.getMarkers().keySet());
    }
    for (var file : universe) {
      if (!Files.isRegularFile(file)) {
        // исчезнувший файл: подвешенное состояние (прежний маркер сохранён,
        // следующий update() повторит попытку) — только при сбое перечитывания
        // владельца в свежем составе. Успешно перечитанный владелец обработал
        // исчезновение (данные применены) — маркер удаляется: подвешенный
        // маркер заставил бы следующий update() снова пометить файл
        // изменённым и циклически репортить RELOADED владельца
        var ownerOpt = freshState.ownerOf(file);
        if (ownerOpt.isEmpty()) {
          ownerOpt = state.ownerOf(file);
        }
        if (ownerOpt.isPresent()) {
          var ownerName = ownerOpt.get().getMdoRef(ScriptVariant.ENGLISH);
          if (freshNames.contains(ownerName) && failedNames.contains(ownerName)) {
            continue;
          }
        }
        newMarkers.remove(file);
        continue;
      }
      if (file.equals(compositionFile)
        || isContainerOwnedFile(file, state.getConfigurationSource(), state.getRoot())) {
        if (headerReloaded) {
          putFreshMarker(newMarkers, file);
        }
        // заголовок не перечитывался или перечитывание упало — прежний маркер
        // сохранён (подвешенное состояние)
        continue;
      }
      var ownerOpt = freshState.ownerOf(file);
      if (ownerOpt.isEmpty()) {
        ownerOpt = state.ownerOf(file);
      }
      if (ownerOpt.isEmpty()) {
        putFreshMarker(newMarkers, file); // файл вне состава — «увиден»
        continue;
      }
      var fullName = ownerOpt.get().getMdoRef(ScriptVariant.ENGLISH);
      if (failedNames.contains(fullName)) {
        continue; // подвешенное состояние: прежний маркер сохранён
      }
      if (appliedNames.contains(fullName)) {
        putFreshMarker(newMarkers, file); // данные применены — свежий маркер
        continue;
      }
      if (!freshNames.contains(fullName)) {
        putFreshMarker(newMarkers, file); // вне свежего состава — «увиден»
        continue;
      }
      // владелец в составе, но не применён (переиспользованный экземпляр):
      // добавленный файл маркера не получает (данные владельца не перечитывались),
      // существующий сохраняет прежний маркер (подвешенное состояние)
    }
    // Прежние владельцы переносятся для файлов с сохранёнными маркерами:
    // свежий обход дерева не содержит записи об исчезнувшем файле
    // (исчезший дескриптор), и без переноса следующий update() не резолвит
    // владельца — пропускает перечитывание и забывает сбой. Прежний маппинг
    // заполняет только отсутствующие записи: свежие владельцы в приоритете
    var owners = new HashMap<>(freshState.getFileOwners());
    for (var entry : state.getFileOwners().entrySet()) {
      if (newMarkers.containsKey(entry.getKey())) {
        owners.putIfAbsent(entry.getKey(), entry.getValue());
      }
    }
    return freshState.withMarkersAndOwners(newMarkers, owners);
  }

  /**
   * Файл, принадлежащий контейнеру, — не имеет владельца в маппинге состава:
   * модуль самого контейнера (Designer: {@code <root>/Ext/*.bsl}; EDT:
   * {@code <root>/src/Configuration/*.bsl}) или входной файл состава
   * автономной конфигурации (Designer: {@code Ext/StandaloneConfigurationContent.bin};
   * EDT: {@code src/Configuration/MobileApplicationContent.scc}). Данные
   * таких файлов обновляются только перечитыванием конфигурации: подмена
   * заголовка переносит свежий список модулей и состав автономного контента
   */
  private static boolean isContainerOwnedFile(Path file, ConfigurationSource source, Path root) {
    var parent = file.getParent();
    if (parent == null) {
      return false;
    }
    var moduleFolder = switch (source) {
      case DESIGNER -> root.resolve("Ext");
      case EDT -> root.resolve("src").resolve(MDOType.CONFIGURATION.nameEn());
      default -> null;
    };
    if (moduleFolder == null || !parent.equals(moduleFolder)) {
      return false;
    }
    var fileName = file.getFileName().toString();
    if (fileName.endsWith(".bsl")) {
      return true;
    }
    // Входные файлы состава автономной конфигурации читает ридер конфигурации
    // (MDCReaderContext.readStandaloneContent): данные обновляются
    // перечитыванием контейнера до публикации маркера файла
    return switch (source) {
      case DESIGNER -> fileName.equals("StandaloneConfigurationContent.bin");
      case EDT -> fileName.equals("MobileApplicationContent.scc");
      default -> false;
    };
  }

  /**
   * Публикует свежий маркер файла, существующего на диске. Файл, исчезнувший
   * между детектом и публикацией маркеров, сохраняет прежний маркер
   * (подвешенное состояние)
   */
  private static void putFreshMarker(Map<Path, SourceState.FileMarker> markers, Path file) {
    try {
      var attrs = Files.readAttributes(file, BasicFileAttributes.class);
      markers.put(file, new SourceState.FileMarker(
        attrs.lastModifiedTime().toMillis(), attrs.size()));
    } catch (IOException e) {
      LOGGER.debug("Не удалось прочитать атрибуты файла при публикации маркера: {}", file, e);
    }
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
   * @param failedNames полные имена объектов с ошибками перечитывания:
   *                    их файлы сохраняют прежние маркеры (подвешенное состояние)
   */
  record ReloadResult(
    Map<String, Object> reloaded,
    List<UpdateReport.Error> errors,
    Set<String> failedNames
  ) {
  }

  /**
   * Результат фазы delta.
   *
   * @param freshObjects свежий набор объектов в порядке источника (fullName → экземпляр)
   * @param changes записи изменений (CREATED/RELOADED/DELETED)
   * @param errors ошибки чтения новых объектов
   * @param failedNames полные имена объектов с ошибками чтения:
   *                    их файлы сохраняют прежние маркеры (подвешенное состояние)
   * @param pendingInlineLanguages отложенные имена новых встроенных языков EDT:
   *                    данные подставляются из свежего списка языков при
   *                    перечитывании заголовка (см. {@code refreshInlineLanguages})
   */
  record DeltaResult(
    Map<String, MD> freshObjects,
    List<UpdateReport.Change> changes,
    List<UpdateReport.Error> errors,
    Set<String> failedNames,
    List<String> pendingInlineLanguages
  ) {
  }

  /**
   * Результат обновления встроенных языков данными свежего контейнера.
   *
   * @param changes изменения для отчёта: CREATED новых встроенных языков
   * @param errors ошибки по именам, не найденным в свежем списке языков
   * @param failedNames неудавшиеся имена: их файлы сохраняют прежние маркеры
   */
  record InlineLanguageRefresh(
    List<UpdateReport.Change> changes,
    List<UpdateReport.Error> errors,
    Set<String> failedNames
  ) {
  }
}
