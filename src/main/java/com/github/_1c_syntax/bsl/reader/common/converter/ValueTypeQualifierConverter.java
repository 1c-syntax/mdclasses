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
package com.github._1c_syntax.bsl.reader.common.converter;

import com.github._1c_syntax.bsl.reader.common.xstream.ReadConverter;
import com.github._1c_syntax.bsl.types.AllowedLength;
import com.github._1c_syntax.bsl.types.DateFractions;
import com.github._1c_syntax.bsl.types.Qualifier;
import com.github._1c_syntax.bsl.types.qualifiers.BinaryDataQualifiers;
import com.github._1c_syntax.bsl.types.qualifiers.DateQualifiers;
import com.github._1c_syntax.bsl.types.qualifiers.NumberQualifiers;
import com.github._1c_syntax.bsl.types.qualifiers.StringQualifiers;
import com.thoughtworks.xstream.converters.UnmarshallingContext;
import com.thoughtworks.xstream.io.HierarchicalStreamReader;
import lombok.extern.slf4j.Slf4j;

import java.util.Locale;

/**
 * Конвертор обработчика типа значения в формате ЕДТ
 */
@Slf4j
@CommonConverter
public class ValueTypeQualifierConverter implements ReadConverter {
  private static final String NONNEGATIVE_VALUE = "Nonnegative";

  @Override
  public Object unmarshal(HierarchicalStreamReader reader, UnmarshallingContext context) {
    // запоминаем тип
    var nodeName = reader.getNodeName();
    long length = 0;
    var allowedLength = AllowedLength.VARIABLE;
    var dateFractions = DateFractions.DATE_TIME;
    var precision = 0;
    var scale = 0;
    var nonNegative = false;

    while (reader.hasMoreChildren()) {
      reader.moveDown();
      var childName = reader.getNodeName().toLowerCase(Locale.ROOT);
      if ("length".equals(childName)) {
        length = Long.parseLong(reader.getValue());
      } else if ("allowedlength".equals(childName)) {
        allowedLength = AllowedLength.valueByName(reader.getValue());
      } else if ("fixed".equals(childName)) {
        var value = Boolean.parseBoolean(reader.getValue());
        allowedLength = value ? AllowedLength.FIXED : AllowedLength.VARIABLE;
      } else if ("datefractions".equals(childName)) {
        dateFractions = DateFractions.valueByName(reader.getValue());
      } else if ("scale".equals(childName) || "fractiondigits".equals(childName)) {
        scale = Integer.parseInt(reader.getValue());
      } else if ("precision".equals(childName) || "digits".equals(childName)) {
        precision = Integer.parseInt(reader.getValue());
      } else if ("nonnegative".equals(childName)) {
        nonNegative = Boolean.parseBoolean(reader.getValue());
      } else if ("allowedsign".equals(childName)) {
        nonNegative = NONNEGATIVE_VALUE.equalsIgnoreCase(reader.getValue());
      } else {
        // Неизвестные дочерние узлы игнорируются
      }
      reader.moveUp();
    }

    return createQualifiers(nodeName, length, allowedLength, dateFractions, precision, scale, nonNegative);
  }

  /**
   * Создание квалификатора по имени узла
   */
  private Qualifier createQualifiers(String nodeName, long length, AllowedLength allowedLength,
                                     DateFractions dateFractions, int precision, int scale, boolean nonNegative) {
    return switch (nodeName.toLowerCase(Locale.ROOT)) {
      case "stringqualifiers" -> StringQualifiers.create(length, allowedLength);
      case "datequalifiers" -> DateQualifiers.create(dateFractions);
      case "numberqualifiers" -> NumberQualifiers.create(precision, scale, nonNegative);
      case "binarydataqualifiers", "binaryqualifiers" -> BinaryDataQualifiers.create(length, allowedLength);
      default -> { // квалификаторы пока не обрабатываются
        LOGGER.warn("Unknown qualifiers {}", nodeName);
        yield Qualifier.EMPTY;
      }
    };
  }

  @Override
  public boolean canConvert(Class type) {
    return type == Qualifier.class;
  }
}
