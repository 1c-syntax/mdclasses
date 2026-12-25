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

import com.github._1c_syntax.bsl.mdo.support.RoleRight;
import com.github._1c_syntax.bsl.reader.MDMerger;
import com.github._1c_syntax.bsl.reader.MDOReader;
import com.github._1c_syntax.bsl.reader.SourcePaths;
import com.github._1c_syntax.bsl.types.MdoReference;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.Delegate;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Представляет результат разрешения конфигурации — результат слияния основной конфигурации
 * с нулем или более расширениями.
 * <p>
 * Создаётся через {@link MDClasses#createSolution(java.nio.file.Path)} и является
 * основным входным классом для потребителей, которым требуется конфигурация с поддержкой расширений.
 *
 */
@Slf4j
@Getter
@Setter(AccessLevel.PACKAGE)
@Builder
@ToString
@EqualsAndHashCode
@AllArgsConstructor(access = AccessLevel.PACKAGE)
public final class Solution implements CF {

  /**
   * Пустое решение (нет объектов метаданных, нет расширений)
   */
  public static final Solution EMPTY = new Solution(
    Configuration.EMPTY, Configuration.EMPTY, Collections.emptyList(), Collections.emptyMap(), null,
    Collections.emptyMap());

  /**
   * Объединенная конфигурация — результат слияния основной конфигурации со всеми расширениями
   */
  @Delegate
  private Configuration mergedConfiguration;

  /**
   * Оригинальная конфигурация без расширений
   */
  @Builder.Default
  private Configuration baseConfiguration = Configuration.EMPTY;

  /**
   * Список расширений, примененных к базовой конфигурации
   */
  @Builder.Default
  private List<ConfigurationExtension> extensions = Collections.emptyList();

  /**
   * Хранит, какой конфигурации или расширению принадлежит объект и какими расширениями
   * был изменен.
   */
  @Builder.Default
  private Map<MdoReference, ObjectProvenance> provenance = Collections.emptyMap();

  /**
   * Метаданные чтения: маркеры файлов и маппинг «файл → объект-владелец».
   * Не данные модели — из сериализации исключено.
   */
  @Getter(AccessLevel.PACKAGE)
  @EqualsAndHashCode.Exclude
  @ToString.Exclude
  private SourceState sourceState;

  /**
   * Индекс членства: путь файла конфигурации контейнера, прочитанного с диска,
   * → контейнер. Строится при чтении решения независимо от доступности
   * базового состояния контейнера: отказанный базовый снимок не скрывает
   * членство. Пополняется аддитивно при обнаружении новых подпроектов в
   * обновлении: членство фиксируется в момент создания контейнера.
   * Изменяемая карта — решением владеет индекс и дополняет его.
   * Не данные модели — из сериализации исключено.
   */
  @Getter(AccessLevel.PACKAGE)
  @EqualsAndHashCode.Exclude
  @ToString.Exclude
  @Builder.Default
  private Map<Path, CF> membershipIndex = new HashMap<>();

  /**
   * Возвращает принадлежность для заданной ссылки на объект метаданных.
   *
   * @param mdoRef ссылка на объект метаданных в объединенной конфигурации
   * @return запись о происхождении, или {@code null}, если объект не отслеживается
   */
  @Nullable
  public ObjectProvenance getProvenance(MdoReference mdoRef) {
    return provenance.get(mdoRef);
  }

  /**
   * Возвращает ссылку на конфигурацию или расширение, которому принадлежит
   * указанный объект метаданных.
   *
   * @param mdoRef ссылка на объект метаданных в объединенной конфигурации
   * @return ссылка на владельца, или {@link MdoReference#EMPTY}, если не найден
   */
  public MdoReference getOwnerRef(MdoReference mdoRef) {
    var prov = provenance.get(mdoRef);
    return prov != null ? prov.getOwnerRef() : MdoReference.EMPTY;
  }

  /**
   * Возвращает конфигурацию или расширение ({@link MDClass}), которому принадлежит
   * указанный объект метаданных.
   * <p>
   * Поиск выполняется сначала в базовой конфигурации, затем последовательно в
   * каждом расширении.
   *
   * @param mdoRef ссылка на объект метаданных в эффективной конфигурации
   * @return владелец {@link MDClass}, или {@code null}, если владелец не найден
   */
  @Nullable
  public MDClass getOwner(MdoReference mdoRef) {
    var ownerRef = getOwnerRef(mdoRef);
    return getOwnerByRef(ownerRef);
  }

  /**
   * Возвращает конфигурацию или расширение ({@link CF}) по ссылке на неё.
   * <p>
   * Позволяет получить экземпляр {@link Configuration} или {@link ConfigurationExtension}
   * из {@code ownerRef}, сохранённого в {@link ObjectProvenance#getOwnerRef()}.
   *
   * @param cfMdoRef ссылка на конфигурацию или расширение
   * @return конфигурация или расширение, или {@code null}, если не найдено
   */
  @Nullable
  public CF getOwnerByRef(MdoReference cfMdoRef) {
    if (cfMdoRef.equals(baseConfiguration.getMdoReference())) {
      return baseConfiguration;
    }
    return extensions.stream()
      .filter(ext -> ext.getMdoReference().equals(cfMdoRef))
      .findFirst()
      .orElse(null);
  }

  /**
   * Проверяет, входит ли конфигурация или расширение в состав решения.
   *
   * @param cf конфигурация или расширение
   * @return {@code true}, если {@code cf} является базовой конфигурацией
   *         или одним из расширений
   */
  public boolean contains(CF cf) {
    return cf == baseConfiguration
      || (cf instanceof ConfigurationExtension ext && extensions.contains(ext));
  }

  /**
   * Проверяет, входит ли конфигурация или расширение в состав решения
   * по ссылке на неё.
   *
   * @param ref ссылка на конфигурацию или расширение
   * @return {@code true}, если {@code ref} соответствует базовой конфигурации
   *         или одному из расширений
   */
  public boolean contains(MdoReference ref) {
    return getOwnerByRef(ref) != null;
  }

  /**
   * Обновляет решение по сверке маркеров (mtime+size) всех файлов с состоянием,
   * зафиксированным при чтении: изменённые контейнеры обновляются, затем решение
   * сливается заново. Изменения состава (новое / исчезнувшее расширения) отражаются
   * в отчёте.
   * <p>
   * Обновление выполняется на месте: идентичность сохраняется, потокобезопасность
   * не гарантируется; {@link #EMPTY} — пустышка: для него возвращается отчёт
   * с ошибкой без мутаций. После обновления прежний результат слияния
   * становится недостижимым — делегирующие методы читают новый.
   * <p>
   * Исключение при чтении исходников контейнера (битый файл, ошибка ввода-вывода)
   * уходит вверх без записи в отчёт: контейнеры, обновлённые до исключения, уже
   * свежи, а поля решения (слияние, состав, маркеры) не подменены — после
   * устранения причины исходников обновление следует повторить.
   *
   * @return агрегированный отчёт об изменениях и ошибках
   */
  @Override
  public UpdateReport update() {
    return doUpdate(null);
  }

  /**
   * Обновляет решение по списку изменённых файлов исходников: пути группируются
   * по корням контейнеров, изменённые контейнеры обновляются, затем решение
   * сливается заново. Путь вне корня решения даёт ошибку в отчёте; путь вне корней
   * контейнеров контейнерам не маршрутизируется (состав в любом случае
   * перечитывается).
   * <p>
   * Остальное — как у {@link #update()}.
   *
   * @param changedFiles список изменённых файлов исходников
   * @return агрегированный отчёт об изменениях и ошибках
   */
  @Override
  public UpdateReport update(Collection<Path> changedFiles) {
    return doUpdate(changedFiles);
  }

  /**
   * Принудительно обновляет всё решение в обход детекта по маркерам: все контейнеры
   * перечитывают всё своё дерево исходников, затем состав перечитывается и результат
   * сливается заново. Страховка от ложного пропуска маркера mtime+size.
   * <p>
   * Идентичность сохраняется, потокобезопасность не гарантируется; {@link #EMPTY} —
   * пустышка: для него возвращается отчёт с ошибкой без мутаций. После возврата
   * метода прежний результат слияния становится недостижимым. Метод объявлен явно,
   * чтобы перекрыть делегирование {@code @Delegate} от {@code mergedConfiguration}.
   * <p>
   * Исключение при чтении исходников контейнера уходит вверх без записи в отчёт:
   * контейнеры, обновлённые до исключения, уже свежи, а поля решения не подменены —
   * после устранения причины исходников обновление следует повторить.
   *
   * @return агрегированный отчёт об изменениях и ошибках
   */
  @Override
  public UpdateReport forceUpdate() {
    return doForceUpdate();
  }

  /**
   * Конвейер обновления (общий для обеих сигнатур {@code update}).
   *
   * @param changedFiles явный список изменённых файлов; {@code null} — детект по маркерам
   * @return агрегированный отчёт
   */
  private UpdateReport doUpdate(@Nullable Collection<Path> changedFiles) {
    // Пустышка (EMPTY) или решение не читалось с диска (нет SourceState):
    // отчёт с ошибкой без мутаций
    if (this == EMPTY || sourceState == null) {
      return UpdateReport.of(List.of(), List.of(new UpdateReport.Error(
        null, null,
        "Решение не читалось с диска (SourceState отсутствует) — обновление невозможно")));
    }

    var errors = new ArrayList<UpdateReport.Error>();

    // 1. Перечитывание состава расширений: новые и исчезнувшие подпроекты
    var composition = reReadExtensions(errors);

    // 2. Детект и группировка изменённых путей по корням контейнеров
    var grouping = groupChangedFiles(changedFiles, composition, errors);
    var grouped = grouping.grouped();

    if (grouped.isEmpty() && composition.changes().isEmpty()) {
      if (grouping.appliedFiltered()) {
        // Все изменённые файлы под корнями контейнеров уже применены
        // компонентами напрямую (прямой update() контейнера через
        // getExtensions()): перечитывать компоненты нечего, но слияние
        // решения устарело — перестроить его и опубликовать маркеры
        // уровня решения
        return mergeReplaceAndRefreshMarkers(new ArrayList<>(), composition, errors);
      }
      // Ничего не изменилось: пустой отчёт, модель не мутируется (подмены полей нет)
      return UpdateReport.of(List.of(), List.copyOf(errors));
    }

    // 3. Обновление изменившихся контейнеров (конвейер Configuration/ConfigurationExtension)
    var changes = new ArrayList<UpdateReport.Change>();
    for (var entry : grouped.entrySet()) {
      var containerReport = entry.getKey() instanceof Configuration configuration
        ? configuration.update(entry.getValue())
        : ((ConfigurationExtension) entry.getKey()).update(entry.getValue());
      changes.addAll(containerReport.getChanges());
      errors.addAll(containerReport.getErrors());
    }

    // 4–6. Финальный шаг: слияние, атомарная подмена полей, маркеры решения
    return mergeReplaceAndRefreshMarkers(changes, composition, errors);
  }

  /**
   * Конвейер принудительного обновления: защитная проверка → перечитывание состава →
   * {@code forceUpdate()} всех контейнеров → финальный шаг (слияние,
   * подмена полей, маркеры).
   *
   * @return агрегированный отчёт
   */
  private UpdateReport doForceUpdate() {
    // Пустышка (EMPTY) или решение не читалось с диска (нет SourceState):
    // отчёт с ошибкой без мутаций
    if (this == EMPTY || sourceState == null) {
      return UpdateReport.of(List.of(), List.of(new UpdateReport.Error(
        null, null,
        "Решение не читалось с диска (SourceState отсутствует) — обновление невозможно")));
    }

    var errors = new ArrayList<UpdateReport.Error>();

    // 1. Перечитывание состава расширений — ПЕРЕД обновлениями контейнеров:
    // новые подпроекты дописываются в конец, исчезнувшие — удаляются
    var composition = reReadExtensions(errors);

    // 2. Принудительное обновление всех контейнеров: каждый перечитывает всё
    // своё дерево в обход маркеров. Базовая конфигурация — если присутствует
    // и её файл конфигурации не исчез: исчезнувший контейнер обновлению не подлежит
    var changes = new ArrayList<UpdateReport.Change>();
    if (!composition.baseSkipped() && baseConfiguration != Configuration.EMPTY) {
      var containerReport = baseConfiguration.forceUpdate();
      changes.addAll(containerReport.getChanges());
      errors.addAll(containerReport.getErrors());
    }
    for (var ext : composition.extensions()) {
      var containerReport = ext.forceUpdate();
      changes.addAll(containerReport.getChanges());
      errors.addAll(containerReport.getErrors());
    }

    // 3. Финальный шаг: слияние, атомарная подмена полей, маркеры решения
    return mergeReplaceAndRefreshMarkers(changes, composition, errors);
  }

  /**
   * Финальный шаг конвейера обновления: слияние со свежими данными контейнеров →
   * атомарная подмена полей {@code mergedConfiguration}, {@code extensions},
   * {@code provenance} (все значения готовы до присваивания) → перезапись
   * маркеров SourceState уровня решения.
   *
   * @param changes     список изменений отчёта (дополняется изменениями состава
   *                    последними — после изменений контейнеров)
   * @param composition результат перечитывания состава
   * @param errors      список ошибок отчёта (дополняется ошибкой перезаписи маркеров)
   * @return агрегированный отчёт с признаком полной замены объединённого
   *         представления (подмена полей выполнена)
   */
  private UpdateReport mergeReplaceAndRefreshMarkers(
    List<UpdateReport.Change> changes,
    CompositionResult composition,
    List<UpdateReport.Error> errors
  ) {
    // Слияние со свежими данными контейнеров
    var mergeResult = MDMerger.mergeAll(baseConfiguration, composition.extensions());

    // Атомарная подмена полей: все значения готовы до присваивания
    setMergedConfiguration(mergeResult.configuration());
    setExtensions(List.copyOf(composition.extensions()));
    setProvenance(mergeResult.provenance());

    // Перезапись маркеров SourceState уровня решения: свежий маркер публикуется
    // только для применённых данных. Файлы под корнями контейнеров наследуют
    // маркеры из состояний контейнеров (обновление контейнера сверяет их:
    // применённые — свежие, подвешенные — прежние); файлы вне корней контейнеров
    // — «увиденные» (свежий маркер); новый файл под контейнером с неприменёнными
    // данными маркера не получает — следующий update() обнаружит его заново.
    // Маркеры состояний контейнеров наследуются полностью, включая подвешенные
    // маркеры файлов, исчезнувших с диска: свежий обход дерева их не видит, а
    // снимок решения не имеет права их терять — иначе следующий update() не
    // повторит попытку обновления такого файла
    try {
      var freshState = SourceState.capture(sourceState.getRoot(), sourceState.getReadSettings());
      var containerStates = containerStates(composition);
      var newMarkers = new HashMap<Path, SourceState.FileMarker>();
      // маркер файла импортируется только из самого глубокого состояния
      // контейнера, покрывающего файл (тот же отбор, что и в цикле ниже):
      // если у самого глубокого состояния маркера файла нет, файл в newMarkers
      // не попадает — маркер неглубокого корня не наследуется, иначе файл
      // считался бы текущим и следующий update() не маршрутизировал бы его
      // расширению
      for (var state : containerStates) {
        for (var entry : state.getMarkers().entrySet()) {
          var file = entry.getKey();
          var deepest = containerStates.stream()
            .filter(other -> file.startsWith(other.getRoot()))
            .max(Comparator.comparingInt(other -> other.getRoot().getNameCount()))
            .orElse(null);
          if (deepest == state) {
            newMarkers.put(file, entry.getValue());
          }
        }
      }
      for (var entry : freshState.getMarkers().entrySet()) {
        var file = entry.getKey();
        // при вложенных корнях (корень одного контейнера покрывает корень
        // другого) файл принадлежит состоянию контейнера с самым глубоким
        // корнем: выбор первого попавшегося состояния продвигал бы маркер
        // чужого файла («увиден» у базы) и терял подвешенный маркер владельца
        var ownerState = containerStates.stream()
          .filter(state -> file.startsWith(state.getRoot()))
          .max(Comparator.comparingInt(state -> state.getRoot().getNameCount()))
          .orElse(null);
        if (ownerState == null) {
          newMarkers.put(file, entry.getValue());
        } else {
          var marker = ownerState.markerOf(file);
          if (marker != null) {
            newMarkers.put(file, marker);
          }
        }
      }
      setSourceState(sourceState.withMarkers(newMarkers));
    } catch (UncheckedIOException e) {
      errors.add(new UpdateReport.Error(null, null,
        "Не удалось перезаписать маркеры исходников решения: " + sourceState.getRoot()));
    }

    // Изменения состава добавляются последними (после изменений контейнеров)
    changes.addAll(composition.changes());
    // Объединённое представление заменено целиком: изменения компонент могли
    // изменить эффективную модель без изменения ссылок — потребитель получает
    // сигнал полной инвалидации кэшей объединённого представления
    return UpdateReport.ofMergedViewReplaced(changes, List.copyOf(errors));
  }

  /**
   * Перечитывание состава расширений: поиск файлов конфигурации под корнем решения
   * и сравнение с известными контейнерами. Новые подпроекты читаются и дописываются
   * в конец списка расширений; исчезнувшие — удаляются. Базовая конфигурация подстановке
   * не подлежит: её аномалии дают ошибку в отчёте.
   * <p>
   * Неполный обход (отказ доступа к каталогу) отсутствие членства не подтверждает:
   * известный контейнер, чей файл конфигурации не найден при неполном обходе,
   * остаётся в составе — файл мог быть скрыт отказом доступа, а не отсутствовать
   *
   * @param errors список ошибок, заполняемый методом
   * @return результат перечитывания состава
   */
  private CompositionResult reReadExtensions(List<UpdateReport.Error> errors) {
    return reReadExtensions(
      MDClasses.findFilesTracked(sourceState.getRoot(), MDClasses.SEARCH_CONFIGURATION),
      errors);
  }

  /**
   * Перечитывание состава решения по результату обхода дерева файлов.
   * Видимость package — для детерминированной проверки поведения при неполном
   * обходе: полнота обхода в реальной файловой системе зависит от прав доступа
   * и не воспроизводится между ОС.
   *
   * @param tracked результат обхода: найденные файлы конфигурации и признак полноты
   * @param errors  список ошибок, заполняемый методом
   * @return результат перечитывания состава
   */
  CompositionResult reReadExtensions(MDClasses.FindFilesResult tracked, List<UpdateReport.Error> errors) {
    var compositionFiles = tracked.files();
    var found = new HashSet<>(compositionFiles);

    // Известные файлы конфигурации контейнеров решения: путь вычисляется по
    // формату, зафиксированному при чтении (SourceState), а не live-детектом
    // по наличию файлов на диске. Чужой файл другого формата в корне
    // контейнера (например, Configuration.xml в корне EDT-расширения:
    // live-детект отдаёт предпочтение Конфигуратору) не должен смещать
    // известный путь — иначе файл конфигурации контейнера становится
    // «новым подпроектом» и контейнер плодится (дубль + CREATED)
    var knownByConfigFile = new LinkedHashMap<Path, CF>();
    var knownByRoot = new LinkedHashMap<Path, CF>();
    if (baseConfiguration != Configuration.EMPTY) {
      var baseState = containerState(baseConfiguration);
      if (baseState != null) {
        knownByConfigFile.put(
          SourcePaths.configurationFilePath(baseState.getConfigurationSource(), baseState.getRoot()),
          baseConfiguration);
        knownByRoot.put(baseState.getRoot(), baseConfiguration);
      }
    }
    for (var ext : extensions) {
      var extState = containerState(ext);
      if (extState != null) {
        knownByConfigFile.put(
          SourcePaths.configurationFilePath(extState.getConfigurationSource(), extState.getRoot()),
          ext);
        knownByRoot.put(extState.getRoot(), ext);
      }
    }
    // Индекс членства: контейнер, базовое состояние которого при чтении не
    // зафиксировано (отказанный снимок), известен решению по пути файла
    // конфигурации, зафиксированному при парном чтении: членство не зависит
    // от доступности базового состояния. Записи индекса о контейнерах,
    // удалённых предыдущим обновлением, пропускаются — состав уже перечитан
    for (var entry : membershipIndex.entrySet()) {
      var container = entry.getValue();
      if (containerState(container) != null) {
        continue;
      }
      var member = container == baseConfiguration
        || extensions.stream().anyMatch(ext -> ext == container);
      if (member) {
        knownByConfigFile.putIfAbsent(entry.getKey(), container);
      }
    }

    var freshExtensions = new ArrayList<>(extensions);
    var compositionChanges = new ArrayList<UpdateReport.Change>();
    var baseSkipped = false;

    // Исчезнувшие подпроекты: известный файл конфигурации не найден при перечитывании.
    // Исключение — только при полном обходе: неполный обход не подтверждает отсутствие
    // файла (каталог мог быть скрыт отказом доступа), известный контейнер сохраняется
    if (tracked.complete()) {
      for (var entry : knownByConfigFile.entrySet()) {
        if (found.contains(entry.getKey())) {
          continue;
        }
        if (entry.getValue() == baseConfiguration) {
          baseSkipped = true;
          errors.add(new UpdateReport.Error(entry.getKey(), null,
            "Файл конфигурации базовой конфигурации исчез — базовая конфигурация подстановке не подлежит"));
        } else if (entry.getValue() instanceof ConfigurationExtension removedExt) {
          freshExtensions.remove(removedExt);
          compositionChanges.add(new UpdateReport.Change(
            removedExt.getMdoReference(), UpdateReport.Kind.DELETED));
        }
      }
    }

    // Новые подпроекты: файлы конфигурации, отсутствующие в известном составе
    for (var configFile : compositionFiles) {
      if (knownByConfigFile.containsKey(configFile)) {
        continue;
      }
      // Кандидат в корне известного контейнера — не новый подпроект: чужой
      // файл другого формата в чужом дереве. Формат сверяется с зафиксированным
      // при чтении контейнером: расхождение — ошибка, кандидат пропускается
      // без мутаций (чтение такого файла привело бы к дублю контейнера)
      var candidateRoot = SourcePaths.sourceRoot(configFile);
      var knownOwner = candidateRoot != null ? knownByRoot.get(candidateRoot) : null;
      if (knownOwner != null) {
        var ownerState = containerState(knownOwner);
        if (ownerState != null) {
          var recorded = ownerState.getConfigurationSource();
          var live = MDOReader.getConfigurationSourceByPath(configFile);
          if (live != recorded) {
            errors.add(new UpdateReport.Error(configFile, null,
              "Формат исходников файла конфигурации не совпадает с зафиксированным при чтении контейнера: "
                + "ожидается " + recorded + ", обнаружен " + live));
            continue;
          }
        }
      }
      MDClass fresh;
      try {
        fresh = MDClasses.createConfiguration(configFile, sourceState.getReadSettings());
      } catch (RuntimeException e) {
        // Битый файл или ошибка чтения: контейнер пропускается, ошибка попадает в отчёт
        errors.add(new UpdateReport.Error(configFile, null,
          "Не удалось прочитать новый контейнер: " + configFile));
        continue;
      }
      if (fresh instanceof ConfigurationExtension freshExt) {
        // Новое расширение дописывается в конец списка — при слиянии применяется последним
        freshExtensions.add(freshExt);
        compositionChanges.add(new UpdateReport.Change(
          freshExt.getMdoReference(), UpdateReport.Kind.CREATED));
        // Членство дописывается в индекс аддитивно: путь дескриптора известен
        // только в момент создания. Если базовое состояние расширения не
        // зафиксировано (смешанный формат корня), индекс — единственный
        // источник знания о членстве для следующего update(): без записи файл
        // конфигурации снова будет распознан как новый (дубль + CREATED), а
        // исчезновение подпроекта не детектируется
        membershipIndex.put(configFile, freshExt);
      } else {
        // Новый контейнер базовой конфигурации: базовая конфигурация подстановке не подлежит
        errors.add(new UpdateReport.Error(configFile, null,
          "Новый контейнер базовой конфигурации — подмена базовой конфигурации решения не поддерживается"));
      }
    }

    return new CompositionResult(freshExtensions, compositionChanges, baseSkipped);
  }

  /**
   * Детект изменённых файлов и группировка по корням контейнеров: изменённые
   * файлы распределяются по контейнерам-владельцам (базовая конфигурация
   * и расширения свежего состава). Исчезнувшие контейнеры и только что
   * прочитанные подпроекты кандидатами не являются.
   *
   * @param changedFiles явный список изменённых файлов или {@code null} — детект по маркерам
   * @param composition  результат перечитывания состава
   * @param errors       список ошибок, заполняемый методом
   * @return контейнер → список путей под его корнем (порядок: база, затем расширения по списку)
   *         и признак отсеянных актуальных файлов
   */
  private GroupingResult groupChangedFiles(
    @Nullable Collection<Path> changedFiles,
    CompositionResult composition,
    List<UpdateReport.Error> errors
  ) {
    var root = sourceState.getRoot();
    var changed = new LinkedHashSet<Path>();
    // Автоматический режим: свежий маркер контейнера отсеивает уже применённые
    // данные (свежепрочитанный подпроект не перечитывает собственные файлы);
    // явный список — утверждение вызывающего, без отсеивания
    var skipCurrent = changedFiles == null;
    if (changedFiles == null) {
      for (var file : sourceState.getMarkers().keySet()) {
        if (!sourceState.isCurrent(file)) {
          changed.add(file);
        }
      }
      // обход дерева: добавленные файлы (нет ни одного маркера) — кандидаты на
      // перечитывание; без обхода пустой отчёт возвращался бы раньше, чем
      // детект контейнера увидел бы новый файл. Недоступные каталоги
      // пропускаются — согласие с поведением SourceState.capture
      try {
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
            if (!sourceState.getMarkers().containsKey(file)) {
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
        LOGGER.warn("Не удалось обойти дерево исходников при детекте решения: {}", root, e);
      }
    } else {
      for (var path : changedFiles) {
        var normalized = path.toAbsolutePath().normalize();
        if (!normalized.startsWith(root)) {
          errors.add(new UpdateReport.Error(path, null, "Путь вне корня решения: " + path));
          continue;
        }
        changed.add(normalized);
      }
    }
    if (changed.isEmpty()) {
      return new GroupingResult(Map.of(), false);
    }

    var grouped = new LinkedHashMap<CF, List<Path>>();
    // отсеянные актуальные файлы: данные применены контейнером напрямую,
    // слияние решения устарело (перечитывать компонент не нужно)
    var appliedFiltered = false;
    if (!composition.baseSkipped() && baseConfiguration != Configuration.EMPTY) {
      var baseState = containerState(baseConfiguration);
      if (baseState != null) {
        appliedFiltered |= addRoutedPaths(grouped, baseConfiguration, baseState, changed, skipCurrent);
      }
    }
    for (var ext : composition.extensions()) {
      var extState = containerState(ext);
      if (extState != null) {
        appliedFiltered |= addRoutedPaths(grouped, ext, extState, changed, skipCurrent);
      }
    }
    return new GroupingResult(grouped, appliedFiltered);
  }

  /**
   * Добавляет в группировку пути, лежащие под корнем контейнера. В автоматическом
   * режиме отсеиваются файлы, чей маркер в состоянии контейнера актуален:
   * данные уже применены (например, только что прочитанный подпроект или
   * прямой update() контейнера через getExtensions())
   *
   * @return true, если есть отсеянный актуальный файл: данные применены
   *         контейнером напрямую, слияние решения устарело
   */
  private static boolean addRoutedPaths(
    Map<CF, List<Path>> grouped,
    CF container,
    SourceState state,
    Set<Path> changed,
    boolean skipCurrent
  ) {
    var root = state.getRoot();
    var underRoot = changed.stream()
      .filter(file -> file.startsWith(root))
      .toList();
    var paths = underRoot.stream()
      .filter(file -> !skipCurrent || !state.isCurrent(file))
      .toList();
    if (!paths.isEmpty()) {
      grouped.put(container, paths);
    }
    return skipCurrent && paths.size() < underRoot.size();
  }

  /**
   * Состояние чтения исходников контейнера; {@code null} — метаданные чтения
   * не фиксировались
   */
  @Nullable
  private static SourceState containerState(MDClass container) {
    if (container instanceof Configuration configuration) {
      return configuration.getSourceState();
    } else if (container instanceof ConfigurationExtension extension) {
      return extension.getSourceState();
    }
    return null;
  }

  /**
   * Состояния чтения исходников контейнеров решения (база и расширения свежего
   * состава) — для наследования маркеров файлов под корнями контейнеров
   */
  private List<SourceState> containerStates(CompositionResult composition) {
    var states = new ArrayList<SourceState>();
    if (baseConfiguration != Configuration.EMPTY) {
      var baseState = containerState(baseConfiguration);
      if (baseState != null) {
        states.add(baseState);
      }
    }
    for (var ext : composition.extensions()) {
      var extState = containerState(ext);
      if (extState != null) {
        states.add(extState);
      }
    }
    return states;
  }

  /**
   * Результат перечитывания состава расширений.
   *
   * @param extensions свежий список расширений (с применёнными добавлением и удалением)
   * @param changes    изменения состава: {@code CREATED} для новых расширений,
   *                   {@code DELETED} для исчезнувших (MdoReference самого расширения)
   * @param baseSkipped нужно ли исключить базовый контейнер из обновления
   *                   (его файл конфигурации исчез)
   */
  record CompositionResult(
    List<ConfigurationExtension> extensions,
    List<UpdateReport.Change> changes,
    boolean baseSkipped
  ) {
  }

  /**
   * Результат группировки изменённых путей.
   *
   * @param grouped         контейнер → список путей под его корнем
   * @param appliedFiltered есть ли отсеянный актуальный файл: данные применены
   *                        контейнером напрямую (прямой update() контейнера),
   *                        слияние решения устарело — перечитывать компоненты
   *                        не нужно, но перестроение слияния обязательно
   */
  private record GroupingResult(
    Map<CF, List<Path>> grouped,
    boolean appliedFiltered
  ) {
  }

  /**
   * Возвращает перечень возможных прав доступа
   */
  public static List<RoleRight> possibleRights() {
    return Configuration.possibleRights();
  }
}
