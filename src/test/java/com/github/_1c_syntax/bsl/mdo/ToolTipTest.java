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
package com.github._1c_syntax.bsl.mdo;

import com.github._1c_syntax.bsl.mdo.children.Dimension;
import com.github._1c_syntax.bsl.mdo.children.Resource;
import com.github._1c_syntax.bsl.mdo.storage.FormData;
import com.github._1c_syntax.bsl.mdo.storage.form.FormButton;
import com.github._1c_syntax.bsl.mdo.storage.form.FormCommand;
import com.github._1c_syntax.bsl.mdo.storage.form.FormDecoration;
import com.github._1c_syntax.bsl.mdo.storage.form.FormElement;
import com.github._1c_syntax.bsl.mdo.storage.form.FormField;
import com.github._1c_syntax.bsl.mdo.storage.form.FormGroup;
import com.github._1c_syntax.bsl.mdo.storage.form.FormTable;
import com.github._1c_syntax.bsl.test_utils.Fixtures;
import com.github._1c_syntax.bsl.types.MultiLanguageString;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.aggregator.ArgumentsAccessor;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Чтение всплывающей подсказки (ToolTip) для элементов формы и реквизитов метаданных.
 *
 * @see <a href="https://github.com/1c-syntax/mdclasses/issues/753">issue #753</a>
 */
class ToolTipTest {

  // --------------------------------------------------
  // Элементы формы
  // --------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_1, Catalogs.Валюты, Catalog.Валюты.Form.ФормаЭлемента",
    "false, ssl_3_1, Catalogs.Валюты, Catalog.Валюты.Form.ФормаЭлемента",
  })
  void shouldReadFormFieldAndGroupToolTip(ArgumentsAccessor argumentsAccessor) {
    var formData = getFormData(argumentsAccessor);

    var group = (FormGroup) findElement(formData.getPlainElements(), "ГруппаНаценка");
    assertThat(group).isNotNull();
    assertThat(group.getToolTip().get("ru"))
      .isEqualTo("Коэффициент, который применяется к курсу основной валюты для вычисления курса текущей валюты.");

    var field = (FormField) findElement(formData.getPlainElements(), "Наценка");
    assertThat(field).isNotNull();
    assertThat(field.getToolTip().get("ru"))
      .isEqualTo("Коэффициент, применяемый к курсу выбранной валюты для вычисления курса текущей валюты");
  }

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_1, Catalogs.ГруппыДоступа, Catalog.ГруппыДоступа.Form.ФормаЭлемента",
    "false, ssl_3_1, Catalogs.ГруппыДоступа, Catalog.ГруппыДоступа.Form.ФормаЭлемента",
  })
  void shouldReadFormTableToolTip(ArgumentsAccessor argumentsAccessor) {
    var formData = getFormData(argumentsAccessor);

    var table = (FormTable) findElement(formData.getPlainElements(), "Пользователи");
    assertThat(table).isNotNull();
    assertThat(table.getToolTip().get("ru")).isEqualTo("Допустимые участники:");
  }

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_1, Catalogs.Заметки, Catalog.Заметки.Form.ФормаЭлемента",
    "false, ssl_3_1, Catalogs.Заметки, Catalog.Заметки.Form.ФормаЭлемента",
  })
  void shouldReadFormDecorationToolTip(ArgumentsAccessor argumentsAccessor) {
    var formData = getFormData(argumentsAccessor);

    var subject = (FormDecoration) findElement(formData.getPlainElements(), "Предмет");
    assertThat(subject).isNotNull();
    assertThat(subject.getToolTip().get("ru")).isEqualTo("Предмет, по которому сделана заметка");

    var author = (FormDecoration) findElement(formData.getPlainElements(), "Автор");
    assertThat(author).isNotNull();
    assertThat(author.getToolTip().get("ru")).isEqualTo("Автор заметки");
  }

  @ParameterizedTest
  @CsvSource({
    "true, mdclasses, DataProcessors.Обработка1, DataProcessor.Обработка1.Form.ЖурналРегистрации",
    "false, mdclasses, DataProcessors.Обработка1, DataProcessor.Обработка1.Form.ЖурналРегистрации",
  })
  void shouldReadFormFieldAndCommandToolTip(ArgumentsAccessor argumentsAccessor) {
    var formData = getFormData(argumentsAccessor);

    var date = (FormField) findElement(formData.getPlainElements(), "Дата");
    assertThat(date).isNotNull();
    assertThat(date.getToolTip().get("ru")).isEqualTo("Дата события в часовом поясе программы.");

    var command = findCommand(formData.getCommands(), "ПросмотрТекущегоСобытияВОтдельномОкне");
    assertThat(command).isNotNull();
    assertThat(command.getToolTip().get("ru")).isEqualTo("Просмотр текущего события в отдельном окне");

    var setFilterCommand = findCommand(formData.getCommands(), "УстановитьОтбор");
    assertThat(setFilterCommand).isNotNull();
    assertThat(setFilterCommand.getToolTip().get("ru")).isEqualTo("Установить отбор");
  }

  @ParameterizedTest
  @CsvSource({
    "true, mdclasses_3_27, CommonForms.ФормаПоиска",
    "false, mdclasses_3_27, CommonForms.ФормаПоиска",
  })
  void shouldReadCommonFormElementAndCommandToolTip(ArgumentsAccessor argumentsAccessor) {
    var mdo = Fixtures.get(argumentsAccessor);
    assertThat(mdo).isInstanceOf(CommonForm.class);

    var formData = ((CommonForm) mdo).getData();
    assertThat(formData).isNotNull();

    var group = (FormGroup) findElement(formData.getPlainElements(), "ГруппаПоискаИстория");
    assertThat(group).isNotNull();
    assertThat(group.getToolTip().get("ru")).isEqualTo("Группа поиска история");

    var command = findCommand(formData.getCommands(), "ВыполнитьПоиск");
    assertThat(command).isNotNull();
    assertThat(command.getToolTip().get("ru")).isEqualTo("Выполнить поиск");
  }

  @ParameterizedTest
  @CsvSource({
    "true, mdclasses, DataProcessors.Обработка1, DataProcessor.Обработка1.Form.ЖурналРегистрации",
    "false, mdclasses, DataProcessors.Обработка1, DataProcessor.Обработка1.Form.ЖурналРегистрации",
  })
  void shouldReturnEmptyToolTipByDefault(ArgumentsAccessor argumentsAccessor) {
    var formData = getFormData(argumentsAccessor);

    // элемент без узла ToolTip -> MultiLanguageString.EMPTY
    var criticality = (FormField) findElement(formData.getPlainElements(), "Критичность");
    assertThat(criticality).isNotNull();
    assertThat(criticality.getToolTip()).isEqualTo(MultiLanguageString.EMPTY);

    // кнопка не имеет собственной подсказки (подсказка берётся из команды) -> default-метод FormElement
    var button = (FormButton) findElement(formData.getPlainElements(), "ПросмотрТекущегоСобытияВОтдельномОкне");
    assertThat(button).isNotNull();
    assertThat(button.getToolTip()).isEqualTo(MultiLanguageString.EMPTY);
  }

  // --------------------------------------------------
  // Реквизиты метаданных
  // --------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_2, Catalogs.СтраныМира",
    "false, ssl_3_2, Catalogs.СтраныМира",
  })
  void shouldReadAttributeToolTip(ArgumentsAccessor argumentsAccessor) {
    var mdo = Fixtures.get(argumentsAccessor);
    assertThat(mdo).isInstanceOf(Catalog.class);

    var attribute = findAttribute(((Catalog) mdo).getAttributes(), "НаименованиеПолное");
    assertThat(attribute).isNotNull();
    assertThat(attribute.getToolTip().get("ru")).isEqualTo("Полное наименование страны мира");
  }

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_2, InformationRegisters.НастройкиВариантовОтчетов",
    "false, ssl_3_2, InformationRegisters.НастройкиВариантовОтчетов",
  })
  void shouldReadDimensionAndResourceToolTip(ArgumentsAccessor argumentsAccessor) {
    var mdo = Fixtures.get(argumentsAccessor);
    assertThat(mdo).isInstanceOf(InformationRegister.class);

    var register = (InformationRegister) mdo;

    var dimension = findDimension(register.getDimensions(), "Вариант");
    assertThat(dimension).isNotNull();
    assertThat(dimension.getToolTip().get("ru"))
      .isEqualTo("Отчет или вариант отчета, для которого установлена настройка");

    var resource = findResource(register.getResources(), "Видимость");
    assertThat(resource).isNotNull();
    assertThat(resource.getToolTip().get("ru"))
      .isEqualTo("Видимость варианта отчета в указанном разделе для указанного пользователя.");
  }

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_2, Catalogs.ГруппыПользователей",
    "false, ssl_3_2, Catalogs.ГруппыПользователей",
  })
  void shouldReadTabularSectionToolTip(ArgumentsAccessor argumentsAccessor) {
    var mdo = Fixtures.get(argumentsAccessor);
    assertThat(mdo).isInstanceOf(Catalog.class);

    var tabularSection = ((Catalog) mdo).getTabularSections().stream()
      .filter(ts -> ts.getName().equals("Состав"))
      .findFirst()
      .orElse(null);
    assertThat(tabularSection).isNotNull();
    assertThat(tabularSection.getToolTip().get("ru")).isEqualTo("Пользователи, входящие в группу");
  }

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_2, Constants.ЗаголовокСистемы",
    "false, ssl_3_2, Constants.ЗаголовокСистемы",
  })
  void shouldReadConstantToolTip(ArgumentsAccessor argumentsAccessor) {
    var mdo = Fixtures.get(argumentsAccessor);
    assertThat(mdo).isInstanceOf(Constant.class);

    assertThat(((Constant) mdo).getToolTip().get("ru"))
      .isEqualTo("Фрагмент заголовка главного окна приложения");
  }

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_2, CommandGroups.Печать",
    "false, ssl_3_2, CommandGroups.Печать",
  })
  void shouldReadCommandGroupToolTip(ArgumentsAccessor argumentsAccessor) {
    var mdo = Fixtures.get(argumentsAccessor);
    assertThat(mdo).isInstanceOf(CommandGroup.class);

    assertThat(((CommandGroup) mdo).getToolTip().get("ru")).isEqualTo("Печать");
  }

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_2, CommonCommands.СценарииСинхронизации",
    "false, ssl_3_2, CommonCommands.СценарииСинхронизации",
  })
  void shouldReadCommonCommandToolTip(ArgumentsAccessor argumentsAccessor) {
    var mdo = Fixtures.get(argumentsAccessor);
    assertThat(mdo).isInstanceOf(CommonCommand.class);

    assertThat(((CommonCommand) mdo).getToolTip().get("ru")).isEqualTo("Сценарии синхронизации данных");
  }

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_2, Documents.ЭлектронноеПисьмоВходящее",
    "false, ssl_3_2, Documents.ЭлектронноеПисьмоВходящее",
  })
  void shouldReadObjectCommandToolTip(ArgumentsAccessor argumentsAccessor) {
    var mdo = Fixtures.get(argumentsAccessor);
    assertThat(mdo).isInstanceOf(Document.class);

    var command = ((Document) mdo).getCommands().stream()
      .filter(c -> c.getName().equals("Ответить"))
      .findFirst()
      .orElse(null);
    assertThat(command).isNotNull();
    assertThat(command.getToolTip().get("ru")).isEqualTo("Ответить");
  }

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_2, Catalogs.ГруппыДоступа",
    "false, ssl_3_2, Catalogs.ГруппыДоступа",
  })
  void shouldReturnEmptyToolTipForTabularSection(ArgumentsAccessor argumentsAccessor) {
    var mdo = Fixtures.get(argumentsAccessor);
    assertThat(mdo).isInstanceOf(Catalog.class);

    // пустой узел ToolTip (Конфигуратор) или его отсутствие (EDT) -> MultiLanguageString.EMPTY
    var tabularSection = ((Catalog) mdo).getTabularSections().stream()
      .filter(ts -> ts.getName().equals("Пользователи"))
      .findFirst()
      .orElse(null);
    assertThat(tabularSection).isNotNull();
    assertThat(tabularSection.getToolTip()).isEqualTo(MultiLanguageString.EMPTY);
  }

  @ParameterizedTest
  @CsvSource({
    "true, ssl_3_1, CommonAttributes.НаименованиеЯзык1",
    "false, ssl_3_1, CommonAttributes.НаименованиеЯзык1",
  })
  void shouldReturnEmptyToolTipForCommonAttribute(ArgumentsAccessor argumentsAccessor) {
    var mdo = Fixtures.get(argumentsAccessor);
    assertThat(mdo).isInstanceOf(CommonAttribute.class);

    // пустой узел ToolTip (Конфигуратор) или его отсутствие (EDT) -> MultiLanguageString.EMPTY
    assertThat(((CommonAttribute) mdo).getToolTip()).isEqualTo(MultiLanguageString.EMPTY);
  }

  // --------------------------------------------------
  // Вспомогательные методы
  // --------------------------------------------------

  private static FormData getFormData(ArgumentsAccessor argumentsAccessor) {
    var mdo = Fixtures.get(argumentsAccessor);
    assertThat(mdo).isNotNull().isInstanceOf(ChildrenOwner.class);

    var formRef = argumentsAccessor.getString(3);
    assertThat(formRef).isNotNull();

    var formOpt = ((ChildrenOwner) mdo).findChild(formRef);
    assertThat(formOpt).isPresent();

    var form = (Form) formOpt.get();
    var formData = form.getData();
    assertThat(formData).isNotNull();
    return formData;
  }

  private static FormElement findElement(List<FormElement> elements, String name) {
    return elements.stream()
      .filter(e -> e.getName().equals(name))
      .findFirst()
      .orElse(null);
  }

  private static FormCommand findCommand(List<FormCommand> commands, String name) {
    return commands.stream()
      .filter(c -> c.getName().equals(name))
      .findFirst()
      .orElse(null);
  }

  private static Attribute findAttribute(List<Attribute> attributes, String name) {
    return attributes.stream()
      .filter(a -> a.getName().equals(name))
      .findFirst()
      .orElse(null);
  }

  private static Dimension findDimension(List<Dimension> dimensions, String name) {
    return dimensions.stream()
      .filter(d -> d.getName().equals(name))
      .findFirst()
      .orElse(null);
  }

  private static Resource findResource(List<Resource> resources, String name) {
    return resources.stream()
      .filter(r -> r.getName().equals(name))
      .findFirst()
      .orElse(null);
  }
}
