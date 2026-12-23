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
import com.github._1c_syntax.bsl.types.ConfigurationSource;
import com.github._1c_syntax.bsl.types.MdoReference;
import lombok.Value;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Метаданные чтения исходников: корень, формат исходников, маркеры файлов
 * (mtime+size), отображение «файл → объект-владелец».
 */
@Value
class SourceState {

  Path root;
  Map<Path, FileMarker> markers;
  Map<Path, MdoReference> fileOwners;
  /** Настройки чтения, переданные при первичном чтении — используются при перечитывании */
  MDCReadSettings readSettings;
  /**
   * Формат исходников, зафиксированны при чтении: пути файла конфигурации
   * вычисляются по нему, а не детектируются заново по наличию файлов на диске
   * (после удаления файла детект откатился бы на другой формат)
   */
  ConfigurationSource configurationSource;
  /**
   * Путь файла описания внешнего источника, использованный при начальном чтении;
   * {@code null} — контейнер модели (путь не требуется). Перечитывание внешнего
   * источника идёт именно по этому пути: исчезновение файла — ошибка, выбор
   * соседнего описания того же типа недопустим (перепривязка чужих данных)
   */
  @Nullable
  Path descriptorPath;

  /**
   * Фиксирует состояние дерева исходников на момент чтения: обход всех файлов,
   * маркеры и маппинг «файл → владелец» (через CompositionReader).
   * Недоступные каталоги пропускаются — согласие с поведением MDClasses.findFiles.
   */
  static SourceState capture(Path root, MDCReadSettings readSettings) {
    var normalizedRoot = root.toAbsolutePath().normalize();
    var composition = CompositionReader.of(normalizedRoot);
    var configurationSource = MDOReader.getConfigurationSourceByPath(normalizedRoot);
    var markers = new HashMap<Path, FileMarker>();
    var owners = new HashMap<Path, MdoReference>();
    try {
      Files.walkFileTree(normalizedRoot, new SimpleFileVisitor<>() {
        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
          markers.put(file, new FileMarker(
            attrs.lastModifiedTime().toMillis(), attrs.size()));
          composition.ownerOf(file).ifPresent(ref -> owners.put(file, ref));
          return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException exc) {
          return FileVisitResult.CONTINUE;
        }
      });
    } catch (IOException e) {
      throw new UncheckedIOException("Не удалось прочитать дерево исходников: " + normalizedRoot, e);
    }
    return new SourceState(normalizedRoot, Map.copyOf(markers), Map.copyOf(owners),
      readSettings, configurationSource, null);
  }

  /**
   * Маркер, зафиксированный при чтении, для указанного файла; null — файл неизвестен
   */
  @Nullable
  FileMarker markerOf(Path file) {
    return markers.get(file.toAbsolutePath().normalize());
  }

  /**
   * Файл на диске соответствует зафиксированному маркеру (mtime+size)?
   * Сбой stat (IOException) или неизвестный файл консервативно считаются
   * «изменённым» (ложное срабатывание безопасно — перегруз объекта).
   */
  boolean isCurrent(Path file) {
    var marker = markers.get(file.toAbsolutePath().normalize());
    if (marker == null) {
      return false;
    }
    try {
      var attrs = Files.readAttributes(file.toAbsolutePath().normalize(), BasicFileAttributes.class);
      return attrs.lastModifiedTime().toMillis() == marker.mtime()
        && attrs.size() == marker.size();
    } catch (IOException e) {
      return false;
    }
  }

  /**
   * Объект-владелец файла (ближайший предок-объект); empty — файл не относится
   * ни к одному объекту модели
   */
  Optional<MdoReference> ownerOf(Path file) {
    return Optional.ofNullable(fileOwners.get(file.toAbsolutePath().normalize()));
  }

  /**
   * Новое состояние с обновлёнными маркерами указанных файлов (остальные поля
   * сохраняются). Файлы, исчезнувшие с диска, из маркеров удаляются.
   */
  SourceState replaceMarkers(Collection<Path> files) {
    var newMarkers = new HashMap<>(markers);
    for (var file : files) {
      var normalized = file.toAbsolutePath().normalize();
      try {
        var attrs = Files.readAttributes(normalized, BasicFileAttributes.class);
        newMarkers.put(normalized, new FileMarker(
          attrs.lastModifiedTime().toMillis(), attrs.size()));
      } catch (IOException e) {
        newMarkers.remove(normalized);
      }
    }
    return withMarkers(newMarkers);
  }

  /**
   * Новое состояние с заданной картой маркеров (остальные поля сохраняются).
   * Используется движком обновления: свежий маркер публикуется только для
   * применённых данных, подвешенные файлы сохраняют прежний маркер
   */
  SourceState withMarkers(Map<Path, FileMarker> newMarkers) {
    return withMarkersAndOwners(newMarkers, fileOwners);
  }

  /**
   * Новое состояние с заданной картой маркеров и картой «файл → владелец»
   * (остальные поля сохраняются). Используется движком обновления: для
   * файлов с сохранёнными (подвешенными) маркерами прежний владелец
   * переносится — свежий обход дерева не содержит запись об исчезнувшем
   * файле, и повторное обновление резолвит владельца и повторно репортит
   * сбой перечитывания
   */
  SourceState withMarkersAndOwners(Map<Path, FileMarker> newMarkers, Map<Path, MdoReference> newOwners) {
    return new SourceState(root, Map.copyOf(newMarkers), Map.copyOf(newOwners), readSettings,
      configurationSource, descriptorPath);
  }

  /**
   * Новое состояние с зафиксированным путём файла описания внешнего источника
   * (остальные поля сохраняются)
   */
  SourceState withDescriptorPath(@Nullable Path newDescriptorPath) {
    return new SourceState(root, markers, fileOwners, readSettings,
      configurationSource, newDescriptorPath);
  }

  /**
   * Маркер файла — состояние на момент чтения.
   *
   * @param mtime время модификации в миллисекундах
   * @param size размер файла в байтах
   */
  record FileMarker(long mtime, long size) {
  }
}
