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
package com.github._1c_syntax.bsl.reader.edt;

import com.github._1c_syntax.bsl.mdclasses.Configuration;
import com.github._1c_syntax.bsl.mdclasses.ExternalReport;
import com.github._1c_syntax.bsl.mdclasses.ExternalSource;
import com.github._1c_syntax.bsl.mdclasses.MDCReadSettings;
import com.github._1c_syntax.bsl.mdclasses.MDClass;
import com.github._1c_syntax.bsl.mdo.Language;
import com.github._1c_syntax.bsl.mdo.children.AccountingFlag;
import com.github._1c_syntax.bsl.mdo.children.Dimension;
import com.github._1c_syntax.bsl.mdo.children.DocumentJournalColumn;
import com.github._1c_syntax.bsl.mdo.children.EnumValue;
import com.github._1c_syntax.bsl.mdo.children.ExtDimensionAccountingFlag;
import com.github._1c_syntax.bsl.mdo.children.ExternalDataSourceCube;
import com.github._1c_syntax.bsl.mdo.children.ExternalDataSourceCubeDimensionTable;
import com.github._1c_syntax.bsl.mdo.children.ExternalDataSourceFunction;
import com.github._1c_syntax.bsl.mdo.children.ExternalDataSourceTable;
import com.github._1c_syntax.bsl.mdo.children.ExternalDataSourceTableField;
import com.github._1c_syntax.bsl.mdo.children.HTTPServiceMethod;
import com.github._1c_syntax.bsl.mdo.children.HTTPServiceURLTemplate;
import com.github._1c_syntax.bsl.mdo.children.IntegrationServiceChannel;
import com.github._1c_syntax.bsl.mdo.children.ObjectAttribute;
import com.github._1c_syntax.bsl.mdo.children.ObjectCommand;
import com.github._1c_syntax.bsl.mdo.children.ObjectForm;
import com.github._1c_syntax.bsl.mdo.children.ObjectTabularSection;
import com.github._1c_syntax.bsl.mdo.children.ObjectTemplate;
import com.github._1c_syntax.bsl.mdo.children.Recalculation;
import com.github._1c_syntax.bsl.mdo.children.Resource;
import com.github._1c_syntax.bsl.mdo.children.StandardAttribute;
import com.github._1c_syntax.bsl.mdo.children.TaskAddressingAttribute;
import com.github._1c_syntax.bsl.mdo.children.WebServiceOperation;
import com.github._1c_syntax.bsl.mdo.children.WebServiceOperationParameter;
import com.github._1c_syntax.bsl.mdo.storage.EmptyFormData;
import com.github._1c_syntax.bsl.mdo.storage.FormData;
import com.github._1c_syntax.bsl.mdo.storage.ManagedFormData;
import com.github._1c_syntax.bsl.mdo.storage.form.FormAttribute;
import com.github._1c_syntax.bsl.mdo.storage.form.FormDynamicListAttribute;
import com.github._1c_syntax.bsl.reader.MDReader;
import com.github._1c_syntax.bsl.reader.SourcePaths;
import com.github._1c_syntax.bsl.reader.common.DataCompositionFields;
import com.github._1c_syntax.bsl.reader.common.context.AbstractReaderContext;
import com.github._1c_syntax.bsl.reader.common.converter.AdditionalIndexesWrapper;
import com.github._1c_syntax.bsl.reader.common.converter.ChildrenWrapper;
import com.github._1c_syntax.bsl.reader.common.converter.DesignerRootWrapper;
import com.github._1c_syntax.bsl.reader.common.xstream.ChildrenLoader;
import com.github._1c_syntax.bsl.reader.common.xstream.ExtendStaxDriver;
import com.github._1c_syntax.bsl.reader.common.xstream.ExtendXStream;
import com.github._1c_syntax.bsl.reader.edt.converter.EDTChildrenConverter;
import com.github._1c_syntax.bsl.reader.edt.converter.EDTConverter;
import com.github._1c_syntax.bsl.reader.edt.converter.Unmarshaller;
import com.github._1c_syntax.bsl.supconf.ParseSupportData;
import com.github._1c_syntax.bsl.types.ConfigurationSource;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.ModuleType;
import com.thoughtworks.xstream.XStream;
import com.thoughtworks.xstream.converters.UnmarshallingContext;
import com.thoughtworks.xstream.core.ClassLoaderReference;
import com.thoughtworks.xstream.core.util.CompositeClassLoader;
import com.thoughtworks.xstream.io.HierarchicalStreamReader;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FilenameUtils;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Optional;

@Slf4j
public class EDTReader implements MDReader {

  /**
   * Файл условного оформления формы
   */
  private static final String CONDITIONAL_APPEARANCE_FILE = "ConditionalAppearance.dcssca";

  /**
   * Каталог дополнительных сведений реквизита формы
   */
  private static final String EXT_INFO_FOLDER = "ExtInfo";

  /**
   * Файл настроек динамического списка
   */
  private static final String LIST_SETTINGS_FILE = "ListSettings.dcss";

  @Getter
  private final ExtendXStream xstream;

  @Getter
  private final Path rootPath;

  @Getter
  private final MDCReadSettings readSettings;

  /**
   * Признак строгой проверки данных формы: в этом режиме существующий,
   * но нечитаемый файл данных формы является ошибкой чтения, а не пустой
   * формой. Флаг ставит вызывающая сторона перечитывания через
   * {@link #setStrictFormData(boolean)}; первичное чтение не строгое.
   * Ридер создаётся на каждое чтение, конкурентных читателей у экземпляра нет
   */
  private boolean strictFormData;

  public EDTReader(Path path, MDCReadSettings readSettings) {
    this.xstream = createXMLMapper();
    var normalizedPath = path.toAbsolutePath();
    var file = normalizedPath.toFile();
    if (file.isFile() && SourcePaths.EDT_CONFIGURATION_FILE.equals(file.getName())) { // передали сам файл, а не каталог
      this.rootPath = computeRootPath(normalizedPath);
    } else {
      this.rootPath = path;
    }
    this.readSettings = readSettings;

    if (!readSettings.skipSupport()) {
      var supportConfigPath = supportConfigPath();
      if (supportConfigPath.toFile().exists()) {
        ParseSupportData.read(supportConfigPath);
      }
    }
  }

  private static Path computeRootPath(Path normalizedPath) {
    var configurationDir = normalizedPath.getParent();
    if (configurationDir == null) {
      throw new IllegalArgumentException(
        "Не удалось определить каталог Configuration для файла " + normalizedPath);
    }
    var srcDir = configurationDir.getParent();
    var projectRoot = srcDir != null ? srcDir.getParent() : null;
    if (srcDir == null || projectRoot == null) {
      throw new IllegalArgumentException(
        "Не удалось определить корень проекта EDT для файла " + normalizedPath);
    }
    return projectRoot;
  }

  @Override
  public ConfigurationSource getConfigurationSource() {
    return ConfigurationSource.EDT;
  }

  @Override
  public MDClass readConfiguration() {
    var mdc = Optional.ofNullable((MDClass) read(
      mdoPath(rootPath, MDOType.CONFIGURATION, MDOType.CONFIGURATION.nameEn())
    ));
    return mdc.orElse(Configuration.EMPTY);
  }

  @Override
  public ExternalSource readExternalSource() {
    var value = read(rootPath);
    if (value instanceof ExternalSource externalSource) {
      return externalSource;
    } else {
      return ExternalReport.EMPTY;
    }
  }

  @Override
  public void setStrictFormData(boolean strict) {
    this.strictFormData = strict;
  }

  @Override
  @Nullable
  public Object read(Path folder, String fullName) {
    var dotPosition = fullName.indexOf('.');
    var type = MDOType.fromValue(fullName.substring(0, dotPosition));
    var name = fullName.substring(dotPosition + 1);

    if (type.isPresent()) {
      Path path;
      var typeValue = type.get();
      if (rootPath.equals(folder)) {
        path = mdoPath(folder, typeValue, name);
      } else {
        path = mdoPath(folder, name);
      }

      if (!path.toFile().exists()
        && (typeValue == MDOType.INTERFACE || typeValue == MDOType.STYLE)) {
        path = unknownMdoPath(folder, typeValue, name);
      }

      return read(path);
    }
    return null;
  }

  @Override
  @Nullable
  public FormData readFormData(Path currentPath, String name, MDOType mdoType) {
    Path formDataPath;
    var basePath = currentPath.getParent().toString();
    if (mdoType == MDOType.COMMON_FORM) {
      formDataPath = Path.of(basePath, "Form.form");
    } else {
      formDataPath = Path.of(basePath, MDOType.FORM.groupName(), name, "Form.form");
    }

    if (!formDataPath.toFile().exists()) {
      return EmptyFormData.EMPTY;
    }
    var formData = (FormData) read(formDataPath);
    if (formData == null && strictFormData) {
      // Файл данных формы существует, но не читается. В строгом режиме
      // (перечитывание) это ошибка чтения, а не пустая форма: исключение
      // остановит чтение, и обновление сообщит об ошибке без мутаций контейнера
      throw new IllegalStateException("Не удалось прочитать данные формы: " + formDataPath);
    }
    if (formData instanceof ManagedFormData managedFormData) {
      return withCompositionSettings(managedFormData, formDataPath.getParent());
    }
    return formData;
  }

  /**
   * Дочитывает настройки компоновки, которые EDT держит отдельными файлами:
   * условное оформление формы лежит рядом с ней, а настройки динамического
   * списка — в каталоге его реквизита
   */
  private ManagedFormData withCompositionSettings(ManagedFormData formData, Path formFolder) {
    var appearanceFields = compositionFields(formFolder.resolve(CONDITIONAL_APPEARANCE_FILE));
    var attributes = formData.getAttributes().stream()
      .map(attribute -> withSettingsFields(attribute, formFolder))
      .toList();
    if (appearanceFields.isEmpty() && attributes.equals(formData.getAttributes())) {
      return formData;
    }
    return formData.toBuilder()
      .clearAttributes()
      .attributes(attributes)
      .clearConditionalAppearanceFields()
      .conditionalAppearanceFields(appearanceFields)
      .build();
  }

  private FormAttribute withSettingsFields(FormAttribute attribute, Path formFolder) {
    if (!(attribute instanceof FormDynamicListAttribute dynamicList)) {
      return attribute;
    }
    var settingsPath = formFolder.resolve(
      Path.of(MDOType.ATTRIBUTE.groupName(), dynamicList.getName(), EXT_INFO_FOLDER, LIST_SETTINGS_FILE));
    var fields = compositionFields(settingsPath);
    if (fields.isEmpty()) {
      return attribute;
    }
    return dynamicList.toBuilder()
      .clearSettingsFields()
      .settingsFields(fields)
      .build();
  }

  /**
   * Поля, названные в настройках компоновки из отдельного файла
   *
   * @param path путь к файлу настроек
   * @return поля; пусто, если файла нет
   */
  private List<String> compositionFields(Path path) {
    if (!path.toFile().exists()) {
      return List.of();
    }
    var reader = new ExtendStaxDriver(this).createReader(path.toFile());
    try {
      return DataCompositionFields.collect(reader);
    } finally {
      reader.close();
    }
  }

  @Override
  public AdditionalIndexesWrapper readAdditionalIndexes(Path currentPath, String name, MDOType mdoType) {
    var additionalIndexesPath = Paths.get(currentPath.getParent().toString(), "AdditionalIndexes.aindex");
    if (additionalIndexesPath.toFile().exists()) {
      var value = read(additionalIndexesPath);
      if (value instanceof AdditionalIndexesWrapper data) {
        return data;
      }
    }
    return AdditionalIndexesWrapper.EMPTY;
  }

  @Override
  public Path moduleFolder(Path mdoPath, MDOType mdoType) {
    if (mdoType == MDOType.EXTERNAL_DATA_SOURCE_TABLE) {
      return mdoPath.getParent().getParent();
    } else if (!MDOType.valuesWithoutChildren().contains(mdoType)) {
      return Paths.get(mdoPath.getParent().toString(), mdoType.groupName());
    } else {
      return mdoTypeFolderPath(mdoPath);
    }
  }

  @Override
  public Path modulePath(Path folder, String name, ModuleType moduleType) {
    if (ModuleType.byMDOType(MDOType.CONFIGURATION).contains(moduleType)) {
      return Paths.get(folder.toString(), MDOType.CONFIGURATION.nameEn(), moduleType.getFileName());
    }
    return Paths.get(folder.toString(), name, moduleType.getFileName());
  }

  @Override
  public Path mdoTypeFolderPath(Path mdoPath) {
    return Paths.get(FilenameUtils.getFullPathNoEndSeparator(
      FilenameUtils.getFullPathNoEndSeparator(mdoPath.toString())));
  }

  @Override
  public String subsystemsNodeName() {
    return "subsystems";
  }

  @Override
  public void unmarshal(HierarchicalStreamReader reader,
                        UnmarshallingContext context,
                        AbstractReaderContext readerContext) {
    Unmarshaller.unmarshal(reader, context, readerContext);
  }

  private ExtendXStream createXMLMapper() {
    var classLoaderReference = new ClassLoaderReference(new CompositeClassLoader());
    var mapper = ExtendXStream.buildMapper(classLoaderReference);
    var xStream = new ExtendXStream(this, classLoaderReference, mapper);

    // необходимо зарегистрировать все используемые классы
    registerClasses(xStream);
    // для каждого типа данных или поля необходимо зарегистрировать конвертер
    ExtendXStream.registerConverters(xStream,
      "com.github._1c_syntax.bsl.reader.edt.converter",
      EDTConverter.class);

    return xStream;
  }

  private static void registerClasses(XStream xStream) {
    xStream.alias("MetaDataObject", DesignerRootWrapper.class); // для чтения неконвертируемых типов
    xStream.alias("accountingFlags", AccountingFlag.class);
    xStream.alias("addressingAttributes", TaskAddressingAttribute.class);
    xStream.alias("attributes", ObjectAttribute.class);
    xStream.alias("columns", DocumentJournalColumn.class);
    xStream.alias("commands", ObjectCommand.class);
    xStream.alias("dimensions", Dimension.class);
    xStream.alias("enumValues", EnumValue.class);
    xStream.alias("extDimensionAccountingFlags", ExtDimensionAccountingFlag.class);
    xStream.alias("forms", ObjectForm.class);
    xStream.alias("integrationServiceChannels", IntegrationServiceChannel.class);
    xStream.alias("languages", Language.class);
    xStream.alias("methods", HTTPServiceMethod.class);
    xStream.alias("operations", WebServiceOperation.class);
    xStream.alias("parameters", WebServiceOperationParameter.class);
    xStream.alias("recalculations", Recalculation.class);
    xStream.alias("resources", Resource.class);
    xStream.alias("tables", ExternalDataSourceTable.class);
    xStream.alias("Table", ExternalDataSourceTable.class);
    xStream.alias("tableFields", ExternalDataSourceTableField.class);
    xStream.alias("tabularSections", ObjectTabularSection.class);
    xStream.alias("templates", ObjectTemplate.class);
    xStream.alias("urlTemplates", HTTPServiceURLTemplate.class);
    xStream.alias("Form", ManagedFormData.class);
    xStream.alias("standardAttributes", StandardAttribute.class);
    xStream.alias("cubes", ExternalDataSourceCube.class);
    xStream.alias("Cube", ExternalDataSourceCube.class);
    xStream.alias("functions", ExternalDataSourceFunction.class);
    xStream.alias("dimensionTables", ExternalDataSourceCubeDimensionTable.class);
    xStream.alias("DimensionTable", ExternalDataSourceCubeDimensionTable.class);
    xStream.alias("fields", ExternalDataSourceTableField.class);
  }

  private Path supportConfigPath() {
    var configurationDir = Paths.get(rootPath.toString(), "src", MDOType.CONFIGURATION.nameEn());
    var distr = Paths.get(configurationDir.toString(), "Configuration.distr");
    if (distr.toFile().exists()) {
      return distr;
    }
    return Paths.get(configurationDir.toString(), "ParentConfigurations.bin");
  }

  @Override
  public Path standaloneContentPath() {
    return Paths.get(rootPath.toString(), "src", MDOType.CONFIGURATION.nameEn(), "MobileApplicationContent.scc");
  }

  /**
   * Читает состав контейнера из файла конфигурации: полные имена дочерних объектов
   * в порядке их следования в файле
   *
   * @param configurationFile путь к файлу конфигурации
   * @return полные имена дочерних объектов; пусто, если файла нет или в нём нет дочерних
   */
  public static List<String> readComposition(Path configurationFile) {
    if (!configurationFile.toFile().exists()) {
      return List.of();
    }
    var loader = new ChildrenLoader<>(new EDTChildrenConverter(), ChildrenWrapper.class, "Configuration");
    return loader.load(configurationFile).getNames();
  }

  private static Path mdoPath(Path rootPath, MDOType type, String name) {
    return SourcePaths.mdoPath(ConfigurationSource.EDT, rootPath, type, name);
  }

  private static Path mdoPath(Path folder, String name) {
    return SourcePaths.mdoPath(ConfigurationSource.EDT, folder, name);
  }

  private static Path unknownMdoPath(Path rootPath, MDOType type, String name) {
    return Paths.get(rootPath.toString(), "unknown", type.groupName(), name + ".xml");
  }

  /**
   * Путь к файлу описания объекта с учётом раскладки EDT: стандартный путь
   * {@code <root>/src/<группа типа>/<Имя>/<Имя>.mdo}, если он существует,
   * иначе для Interface/Style — резервный путь {@code <root>/unknown/<группа типа>/<Имя>.xml}
   * (так EDT хранит дескрипторы этих объектов). Для прочих форматов исходников
   * возвращается стандартный путь. Логика зеркалирует чтение объекта в {@link #read}.
   *
   * @param source формат исходников
   * @param root   корень исходников контейнера
   * @param type   тип объекта
   * @param name   имя объекта
   * @return путь к файлу описания объекта
   */
  public static Path effectiveDescriptorPath(ConfigurationSource source, Path root, MDOType type, String name) {
    var path = SourcePaths.mdoPath(source, root, type, name);
    if (path.toFile().exists()) {
      return path;
    }
    if (source == ConfigurationSource.EDT && (type == MDOType.INTERFACE || type == MDOType.STYLE)) {
      return unknownMdoPath(root, type, name);
    }
    return path;
  }
}
