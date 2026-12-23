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

import com.github._1c_syntax.bsl.mdo.Attribute;
import com.github._1c_syntax.bsl.mdo.MD;
import com.github._1c_syntax.bsl.mdo.Module;
import com.github._1c_syntax.bsl.mdo.TabularSection;
import com.github._1c_syntax.bsl.mdo.children.ObjectCommand;
import com.github._1c_syntax.bsl.mdo.children.ObjectForm;
import com.github._1c_syntax.bsl.mdo.children.ObjectTemplate;
import com.github._1c_syntax.bsl.mdo.support.DefaultFormKind;
import com.github._1c_syntax.bsl.mdo.utils.LazyLoader;
import com.github._1c_syntax.bsl.reader.MDOReader;
import com.github._1c_syntax.bsl.types.ConfigurationSource;
import com.github._1c_syntax.bsl.types.MdoReference;
import com.github._1c_syntax.bsl.types.MultiLanguageString;
import com.github._1c_syntax.utils.Lazy;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Builder.Default;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.Singular;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Внешняя обработка
 */
@Getter
@Setter(AccessLevel.PACKAGE)
@Builder(toBuilder = true)
@ToString(of = {"name", "uuid"})
@EqualsAndHashCode(of = {"name", "uuid"})
public class ExternalDataProcessor implements ExternalSource {

  @Default
  String uuid = "";
  @Default
  String name = "";
  @Default
  MdoReference mdoReference = MdoReference.EMPTY;
  @Default
  String comment = "";
  @Default
  MultiLanguageString synonym = MultiLanguageString.EMPTY;

  @Default
  List<Module> modules = Collections.emptyList();
  /** Кэш всех модулей внешнего обработчика; сбрасывается при invalidateCaches() */
  private final Lazy<List<Module>> allModules = new Lazy<>(() -> LazyLoader.computeAllModules(this));

  @Default
  ConfigurationSource configurationSource = ConfigurationSource.EMPTY;

  @Singular
  List<ObjectCommand> commands;

  @Singular
  List<Attribute> attributes;

  @Singular
  List<TabularSection> tabularSections;

  /** Кэш списка полей хранения (реквизиты и табличные части); сбрасывается при invalidateCaches() */
  private final Lazy<List<MD>> storageFields = new Lazy<>(() -> LazyLoader.computeStorageFields(this));
  /** Кэш плоского списка полей хранения, включая поля табличных частей; сбрасывается при invalidateCaches() */
  private final Lazy<List<MD>> plainStorageFields = new Lazy<>(() -> LazyLoader.computePlainStorageFields(this));

  @Singular
  List<ObjectForm> forms;

  @Singular
  List<ObjectTemplate> templates;

  /** Кэш списка дочерних объектов; сбрасывается при invalidateCaches() */
  private final Lazy<List<MD>> children = new Lazy<>(() -> LazyLoader.computeChildren(this));
  /** Кэш плоского списка всех дочерних объектов по иерархии вниз; сбрасывается при invalidateCaches() */
  private final Lazy<List<MD>> plainChildren = new Lazy<>(() -> LazyLoader.computePlainChildren(this));

  /**
   * Ссылка на форму по умолчанию
   */
  @Default
  MdoReference defaultForm = MdoReference.EMPTY;

  /**
   * Ссылка на дополнительную форму
   */
  @Default
  MdoReference auxiliaryForm = MdoReference.EMPTY;

  /** Кэш соответствия возможных форм по умолчанию; сбрасывается при invalidateCaches() */
  private final Lazy<Map<DefaultFormKind, MdoReference>> defaultFormMap = new Lazy<>(() -> createDefaultFormMap());

  /**
   * Метаданные чтения: маркеры файлов и маппинг «файл → объект-владелец».
   * Не данные модели — из сериализации исключено.
   */
  @Getter(AccessLevel.PACKAGE)
  SourceState sourceState;

  /**
   * Возвращает все модули внешнего обработчика
   */
  @Override
  public List<Module> getAllModules() {
    return allModules.getOrCompute();
  }

  /**
   * Возвращает список полей хранения (реквизиты и табличные части)
   */
  @Override
  public List<MD> getStorageFields() {
    return storageFields.getOrCompute();
  }

  /**
   * Возвращает плоский список полей хранения, включая поля табличных частей
   */
  @Override
  public List<MD> getPlainStorageFields() {
    return plainStorageFields.getOrCompute();
  }

  /**
   * Возвращает список дочерних объектов
   */
  public List<MD> getChildren() {
    return children.getOrCompute();
  }

  /**
   * Возвращает плоский список всех дочерних объектов по иерархии вниз
   */
  @Override
  public List<MD> getPlainChildren() {
    return plainChildren.getOrCompute();
  }

  /**
   * Возвращает соответствие возможных форм по умолчанию
   */
  public Map<DefaultFormKind, MdoReference> getDefaultFormMap() {
    return defaultFormMap.getOrCompute();
  }

  /**
   * Сбрасывает все кэши вычисляемых представлений: следующее обращение
   * пересчитает значения от текущего состояния модели.
   */
  void invalidateCaches() {
    allModules.clear();
    storageFields.clear();
    plainStorageFields.clear();
    children.clear();
    plainChildren.clear();
    defaultFormMap.clear();
  }

  /**
   * Обновляет модель по списку изменённых файлов исходников: список доверяется
   * вызывающей стороне, любой путь под корнем контейнера влечёт полное
   * перечитывание контейнера (изменения отдельных объектов не выделяются);
   * путь вне корня даёт ошибку в отчёте.
   * <p>
   * Обновление выполняется на месте: идентичность сохраняется; битый файл
   * описания даёт ошибку в отчёте, контейнер остаётся нетронутым.
   *
   * @param changedFiles список изменённых файлов исходников
   * @return отчёт об обновлении
   */
  @Override
  public UpdateReport update(Collection<Path> changedFiles) {
    return doUpdate(changedFiles);
  }

  /**
   * Обновляет модель по сверке маркеров (mtime+size) всех файлов исходников
   * с состоянием, зафиксированным при чтении: любое расхождение (изменённый,
   * исчезнувший или добавленный файл) влечёт полное перечитывание контейнера.
   * Без изменений — пустой отчёт, модель не мутируется.
   *
   * @return отчёт об обновлении
   */
  @Override
  public UpdateReport update() {
    return doUpdate(null);
  }

  /**
   * Конвейер обновления (общий для обеих сигнатур {@code update}).
   *
   * @param changedFiles явный список изменённых файлов; {@code null} — детект по маркерам
   * @return отчёт об обновлении
   */
  private UpdateReport doUpdate(@Nullable Collection<Path> changedFiles) {
    // Защита от мутации EMPTY не требуется: пустышки EMPTY
    // у ExternalDataProcessor нет; защитная проверка
    // sourceState == null выполняется в UpdateEngine.runExternalSource
    return UpdateEngine.runExternalSource(this, changedFiles,
      this::getSourceState,
      this::setSourceState,
      this::invalidateCaches,
      (Path mdoPath, MDCReadSettings readSettings) -> {
        // перечитывание: строгая проверка — существующий, но нечитаемый файл
        // данных формы ошибка перечитывания (первичное чтение не строгое)
        var fresh = MDOReader.rereadExternalSource(mdoPath, readSettings);
        // Контракт ридеров: при ошибке разбора (битый или исчезнувший файл
        // описания) исключение не бросается — возвращается разделяемый
        // ExternalReport.EMPTY; чужой тип — признак неудачи, а не данные
        // для копирования
        return fresh instanceof ExternalDataProcessor processor ? processor : null;
      },
      (target, fresh) -> ((ExternalDataProcessor) target).copyDataFrom((ExternalDataProcessor) fresh));
  }

  /**
   * Копирует данные из свежепрочитанного объекта в этот контейнер (обновление на месте).
   * <p>
   * Механическая энумерация полей модели; кэши вычисляемых представлений не
   * копируются — их сброс выполняет {@link #invalidateCaches()}, поле sourceState
   * устанавливается отдельно конвейером обновления.
   *
   * @param fresh свежепрочитанный объект
   */
  void copyDataFrom(ExternalDataProcessor fresh) {
    this.uuid = fresh.uuid;
    this.name = fresh.name;
    this.mdoReference = fresh.mdoReference;
    this.comment = fresh.comment;
    this.synonym = fresh.synonym;
    this.modules = fresh.modules;
    this.configurationSource = fresh.configurationSource;
    this.commands = fresh.commands;
    this.attributes = fresh.attributes;
    this.tabularSections = fresh.tabularSections;
    this.forms = fresh.forms;
    this.templates = fresh.templates;
    this.defaultForm = fresh.defaultForm;
    this.auxiliaryForm = fresh.auxiliaryForm;
  }

  private Map<DefaultFormKind, MdoReference> createDefaultFormMap() {
    return Map.ofEntries(
      Map.entry(DefaultFormKind.DEFAULT_FORM, getDefaultForm()),
      Map.entry(DefaultFormKind.AUX_FORM, getAuxiliaryForm())
    );
  }
}
