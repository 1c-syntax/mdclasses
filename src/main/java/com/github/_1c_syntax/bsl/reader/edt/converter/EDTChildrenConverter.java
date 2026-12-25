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
package com.github._1c_syntax.bsl.reader.edt.converter;

import com.github._1c_syntax.bsl.reader.common.converter.ChildrenWrapper;
import com.github._1c_syntax.bsl.reader.common.xstream.ReadConverter;
import com.github._1c_syntax.bsl.types.MDOType;
import com.thoughtworks.xstream.converters.UnmarshallingContext;
import com.thoughtworks.xstream.io.HierarchicalStreamReader;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Читает список дочерних объектов из файла конфигурации (формат EDT):
 * дети корня — повторяющиеся узлы имён групп с полными именами;
 * тег узла — имя группы типа.
 * Исключение — вложенный узел {@code <languages>}: языки EDT хранятся внутри
 * файла конфигурации сложным содержимым (не строкой-именем), имя вычленяется
 * из дочернего узла {@code <name>} и форматируется как «Language.<имя>» —
 * единый с Конфигуратором формат.
 * Передаётся в ChildrenLoader явно, сканированием не регистрируется.
 */
public class EDTChildrenConverter implements ReadConverter {

  /**
   * Имена групп типов в нижнем регистре: дочерний узел файла конфигурации попадает
   * в состав, если его тег совпадает с именем группы типа
   */
  private static final Set<String> GROUP_NAMES = computeGroupNames();

  /** Имя группы языков в нижнем регистре: узел хранит данные сложным содержимым */
  private static final String LANGUAGE_GROUP_NAME =
    MDOType.LANGUAGE.groupName().toLowerCase(Locale.ROOT);

  /** Узел имени внутри узла языка */
  private static final String NAME_NODE = "name";

  @Override
  public Object unmarshal(HierarchicalStreamReader reader, UnmarshallingContext context) {
    var names = new ArrayList<String>();
    while (reader.hasMoreChildren()) {
      reader.moveDown();
      var groupName = reader.getNodeName().toLowerCase(Locale.ROOT);
      var fullName = reader.getValue();
      if (!GROUP_NAMES.contains(groupName)) {
        reader.moveUp();
        continue;
      }
      if (fullName != null && fullName.contains(".")) {
        names.add(fullName.trim());
      } else if (LANGUAGE_GROUP_NAME.equals(groupName)) {
        // язык: текст узла не полное имя (сложное содержимое с <name> внутри) — вычленяем имя
        var languageName = readChildText(reader, NAME_NODE);
        if (languageName != null && !languageName.isBlank()) {
          names.add(MDOType.LANGUAGE.nameEn() + "." + languageName.trim());
        }
      }
      reader.moveUp();
    }
    return new ChildrenWrapper(List.copyOf(names));
  }

  /**
   * Читает текст непосредственного дочернего узла по имени;
   * null — узел отсутствует или не имеет текста
   */
  private static @Nullable String readChildText(HierarchicalStreamReader reader, String childName) {
    while (reader.hasMoreChildren()) {
      reader.moveDown();
      var text = childName.equals(reader.getNodeName()) ? reader.getValue() : null;
      reader.moveUp();
      if (text != null) {
        return text;
      }
    }
    return null;
  }

  private static Set<String> computeGroupNames() {
    return Arrays.stream(MDOType.values())
      .map(type -> type.groupName().toLowerCase(Locale.ROOT))
      .collect(Collectors.toUnmodifiableSet());
  }

  @Override
  public boolean canConvert(Class type) {
    return ChildrenWrapper.class.isAssignableFrom(type);
  }
}
