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
package com.github._1c_syntax.bsl.reader;

import com.github._1c_syntax.bsl.types.ConfigurationSource;
import com.github._1c_syntax.bsl.types.MDOType;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Раскладка файлов исходников контейнера метаданных по формату записи.
 */
@UtilityClass
public class SourcePaths {

  /**
   * Имя файла конфигурации в формате Конфигуратора
   */
  public static final String DESIGNER_CONFIGURATION_FILE = "Configuration.xml";

  /**
   * Имя файла конфигурации в формате EDT
   */
  public static final String EDT_CONFIGURATION_FILE = "Configuration.mdo";

  /**
   * Путь к файлу конфигурации контейнера (конфигурации или расширения):
   * Конфигуратор — {@code <root>/Configuration.xml},
   * EDT — {@code <root>/src/Configuration/Configuration.mdo}
   *
   * @param source формат исходников
   * @param root   корень исходников контейнера
   * @return путь к файлу конфигурации
   */
  public static Path configurationFilePath(ConfigurationSource source, Path root) {
    return mdoPath(source, root, MDOType.CONFIGURATION, MDOType.CONFIGURATION.nameEn());
  }

  /**
   * Путь к файлу описания объекта в каталоге типа:
   * Конфигуратор — {@code <каталог типа>/<Имя>.xml},
   * EDT — {@code <каталог типа>/<Имя>/<Имя>.mdo}
   *
   * @param source формат исходников
   * @param folder каталог типа объекта
   * @param name   имя объекта
   * @return путь к файлу описания объекта
   */
  public static Path mdoPath(ConfigurationSource source, Path folder, String name) {
    return switch (source) {
      case EDT -> Paths.get(folder.toString(), name, name + ".mdo");
      default -> Paths.get(folder.toString(), name + ".xml");
    };
  }

  /**
   * Путь к файлу описания объекта по типу и имени, отсчитывая от корня исходников
   *
   * @param source формат исходников
   * @param root   корень исходников контейнера
   * @param type   тип объекта
   * @param name   имя объекта
   * @return путь к файлу описания объекта
   */
  public static Path mdoPath(ConfigurationSource source, Path root, MDOType type, String name) {
    return mdoPath(source, typeFolder(source, root, type), name);
  }

  /**
   * Каталог объекта — в нём лежат модули и прочие файлы объекта:
   * Конфигуратор — {@code <root>/<группа типа>/<Имя>},
   * EDT — {@code <root>/src/<группа типа>/<Имя>}
   *
   * @param source формат исходников
   * @param root   корень исходников контейнера
   * @param type   тип объекта
   * @param name   имя объекта
   * @return путь к каталогу объекта
   */
  public static Path objectFolderPath(ConfigurationSource source, Path root, MDOType type, String name) {
    return typeFolder(source, root, type).resolve(name);
  }

  /**
   * Корень дерева исходников по пути к файлу или каталогу. Путь приводится к
   * абсолютному нормализованному виду до обхода родителей: относительный путь
   * и путь с избыточными сегментами («.» и «..») не дают ложного корня.
   * Для файла конфигурации EDT ({@code <root>/src/Configuration/Configuration.mdo})
   * корень отсчитывается на три уровня вверх (файл → каталог Configuration →
   * каталог src → каталог проекта), иначе — родительский каталог пути;
   * каталог — сам себе корень.
   *
   * @param path путь к файлу или каталогу
   * @return корень дерева исходников или {@code null}, если у пути нет родительского
   *         каталога (корень файловой системы)
   */
  @Nullable
  public static Path sourceRoot(Path path) {
    var normalized = path.toAbsolutePath().normalize();
    if (!normalized.toFile().isFile()) {
      return normalized;
    }
    if (EDT_CONFIGURATION_FILE.equals(normalized.getFileName().toString())) {
      var configurationDir = normalized.getParent();
      var srcDir = configurationDir != null ? configurationDir.getParent() : null;
      var projectRoot = srcDir != null ? srcDir.getParent() : null;
      if (projectRoot != null) {
        return projectRoot;
      }
    }
    return normalized.getParent();
  }

  /**
   * Каталог файлов типа: Конфигуратор — {@code <root>/<группа типа>},
   * EDT — {@code <root>/src/<группа типа>}
   *
   * @param source формат исходников
   * @param root   корень исходников контейнера
   * @param type   тип объекта
   * @return путь к каталогу типа
   */
  private static Path typeFolder(ConfigurationSource source, Path root, MDOType type) {
    return switch (source) {
      case EDT -> Paths.get(root.toString(), "src", type.groupName());
      default -> Paths.get(root.toString(), type.groupName());
    };
  }
}
