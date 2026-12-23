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

import com.github._1c_syntax.bsl.reader.MDOReader;
import com.github._1c_syntax.bsl.reader.SourcePaths;
import com.github._1c_syntax.bsl.reader.edt.EDTReader;
import com.github._1c_syntax.bsl.types.ConfigurationSource;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import com.github._1c_syntax.utils.Lazy;
import lombok.Getter;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Читатель состава контейнера (конфигурации или расширения): дочерние объекты
 * в порядке источника, пути к их файлам и соответствие
 * «файл исходников — объект-владелец»
 */
class CompositionReader {

  @Getter
  private final ConfigurationSource configurationSource;

  @Getter
  private final Path root;

  @Getter
  private final Path configurationFilePath;

  private final Lazy<List<Entry>> composition = new Lazy<>(this::computeComposition);

  private final Lazy<Map<Path, MdoReference>> ownerByPath = new Lazy<>(this::computeOwnerIndex);

  private CompositionReader(ConfigurationSource configurationSource, Path root) {
    this.configurationSource = configurationSource;
    this.root = root;
    this.configurationFilePath = SourcePaths.configurationFilePath(configurationSource, root);
  }

  /**
   * Создаёт читатель по корню исходников контейнера; формат исходников определяется
   * по файлу конфигурации. Для неизвестного корня состав будет пустым
   */
  static CompositionReader of(Path root) {
    var normalized = root.toAbsolutePath().normalize();
    return new CompositionReader(MDOReader.getConfigurationSourceByPath(normalized), normalized);
  }

  /**
   * Дочерние объекты в порядке источника
   */
  List<Entry> readComposition() {
    return composition.getOrCompute();
  }

  List<String> compositionFullNames() {
    return readComposition().stream().map(Entry::fullName).toList();
  }

  /**
   * Путь к файлу описания объекта по записи состава: для EDT учитывается
   * резервное хранение дескрипторов Interface/Style в каталоге unknown
   */
  Path objectFilePath(Entry entry) {
    return EDTReader.effectiveDescriptorPath(configurationSource, root, entry.type(), entry.name());
  }

  /**
   * Объект-владелец файла: файл объекта, каталог объекта или ближайший предок-объект
   * (модули лежат внутри каталога объекта, напр. Ext/...)
   */
  Optional<MdoReference> ownerOf(Path file) {
    var owners = ownerByPath.getOrCompute();
    var current = file.toAbsolutePath().normalize();
    while (current != null && current.startsWith(root)) {
      var owner = owners.get(current);
      if (owner != null) {
        return Optional.of(owner);
      }
      current = current.getParent();
    }
    return Optional.empty();
  }

  private List<Entry> computeComposition() {
    if (!configurationFilePath.toFile().exists()) {
      return List.of();
    }
    var fullNames = MDOReader.readComposition(configurationSource, configurationFilePath);
    var result = new ArrayList<Entry>();
    for (var fullName : fullNames) {
      var dotPosition = fullName.indexOf('.');
      var type = MDOType.fromValue(fullName.substring(0, dotPosition));
      if (type.isPresent()) {
        result.add(new Entry(type.get(), fullName.substring(dotPosition + 1), fullName));
      }
    }
    return List.copyOf(result);
  }

  private Map<Path, MdoReference> computeOwnerIndex() {
    var index = new HashMap<Path, MdoReference>();
    for (var entry : readComposition()) {
      var reference = MdoReference.create(entry.type(), entry.name());
      index.put(EDTReader.effectiveDescriptorPath(configurationSource, root, entry.type(), entry.name()), reference);
      index.put(SourcePaths.objectFolderPath(configurationSource, root, entry.type(), entry.name()), reference);
    }
    return Map.copyOf(index);
  }

  /**
   * Запись состава: тип, имя и полное имя объекта
   */
  record Entry(MDOType type, String name, String fullName) {
  }
}
