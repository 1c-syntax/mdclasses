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
package com.github._1c_syntax.bsl.reader.designer.converter;

import com.github._1c_syntax.bsl.reader.common.converter.ChildrenWrapper;
import com.github._1c_syntax.bsl.reader.common.xstream.ReadConverter;
import com.github._1c_syntax.bsl.types.MDOType;
import com.thoughtworks.xstream.converters.UnmarshallingContext;
import com.thoughtworks.xstream.io.HierarchicalStreamReader;

import java.util.ArrayList;
import java.util.List;

/**
 * Читает список дочерних объектов из файла конфигурации (формат Конфигуратора):
 * корень > Configuration > ChildObjects; тег — имя типа, текст — имя объекта.
 * Передаётся в ChildrenLoader явно, сканированием не регистрируется.
 */
public class DesignerChildrenConverter implements ReadConverter {

  private static final String CHILD_OBJECTS_NODE = "ChildObjects";

  @Override
  public Object unmarshal(HierarchicalStreamReader reader, UnmarshallingContext context) {
    var names = new ArrayList<String>();
    // структура файла конфигурации Конфигуратора: корень > Configuration > список дочерних
    if (reader.hasMoreChildren()) {
      reader.moveDown(); // Configuration
      collectChildNames(reader, names);
      reader.moveUp();
    }
    return new ChildrenWrapper(List.copyOf(names));
  }

  /**
   * Ищет среди непосредственных потомков текущего узла узел со списком дочерних
   * и читает из него полные имена
   */
  private void collectChildNames(HierarchicalStreamReader reader, List<String> names) {
    while (reader.hasMoreChildren()) {
      reader.moveDown();
      if (CHILD_OBJECTS_NODE.equals(reader.getNodeName())) {
        readChildNames(reader, names);
        reader.moveUp();
        return;
      }
      reader.moveUp();
    }
  }

  /**
   * Читает полные имена дочерних объектов: тег — имя типа, текст — имя объекта
   */
  private void readChildNames(HierarchicalStreamReader reader, List<String> names) {
    while (reader.hasMoreChildren()) {
      reader.moveDown();
      var type = MDOType.fromValue(reader.getNodeName());
      var name = reader.getValue();
      if (type.isPresent() && name != null && !name.isBlank()) {
        names.add(type.get().nameEn() + "." + name.trim());
      }
      reader.moveUp();
    }
  }

  @Override
  public boolean canConvert(Class type) {
    return ChildrenWrapper.class.isAssignableFrom(type);
  }
}
