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
package com.github._1c_syntax.bsl.reader.common.xstream;

import com.thoughtworks.xstream.XStream;
import com.thoughtworks.xstream.io.StreamException;
import com.thoughtworks.xstream.io.xml.StaxDriver;
import com.thoughtworks.xstream.security.WildcardTypePermission;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Лёгкий загрузчик XStream для чтения списка дочерних объектов из файла конфигурации.
 * Инициализируется отдельно от {@link ExtendXStream}: конвертер и класс маппинга
 * передаются явно, без сканирования пакетов и без регистрации алиасов
 * всех типов метаданных.
 *
 * @param <T> тип объекта, который конвертер строит из файла конфигурации
 */
public class ChildrenLoader<T> {

  private final XStream xStream;
  private final Class<T> mappingClass;

  /**
   * @param converter       конвертер, читающий список дочерних объектов
   * @param mappingClass    класс, в который сопоставляется корневой элемент файла конфигурации
   * @param rootElementName имя корневого элемента файла конфигурации
   */
  public ChildrenLoader(ReadConverter converter, Class<T> mappingClass, String rootElementName) {
    this.mappingClass = mappingClass;
    xStream = new XStream(new StaxDriver());
    xStream.setMode(XStream.NO_REFERENCES);
    xStream.addPermission(new WildcardTypePermission(new String[]{"com.github._1c_syntax.**"}));
    xStream.registerConverter(converter, XStream.PRIORITY_VERY_HIGH);
    xStream.alias(rootElementName, mappingClass);
  }

  /**
   * Читает файл конфигурации. Битый файл пробрасывает исключение:
   * обновление прерывается, модель остаётся нетронутой. Поток закрывается
   * независимо от результата разбора: открытый дескриптор блокирует
   * удаление файла на Windows.
   *
   * @param configurationFile путь к файлу конфигурации
   * @return объект, построенный конвертером
   */
  public T load(Path configurationFile) {
    try (InputStream stream = Files.newInputStream(configurationFile)) {
      return mappingClass.cast(xStream.fromXML(stream));
    } catch (IOException e) {
      throw new StreamException(e);
    }
  }
}
