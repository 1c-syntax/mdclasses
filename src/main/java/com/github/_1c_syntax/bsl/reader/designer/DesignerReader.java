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
package com.github._1c_syntax.bsl.reader.designer;

import com.github._1c_syntax.bsl.mdclasses.Configuration;
import com.github._1c_syntax.bsl.mdclasses.ExternalReport;
import com.github._1c_syntax.bsl.mdclasses.ExternalSource;
import com.github._1c_syntax.bsl.mdclasses.MDCReadSettings;
import com.github._1c_syntax.bsl.mdclasses.MDClass;
import com.github._1c_syntax.bsl.mdo.ExchangePlan;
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
import com.github._1c_syntax.bsl.mdo.children.PredefinedValue;
import com.github._1c_syntax.bsl.mdo.children.Recalculation;
import com.github._1c_syntax.bsl.mdo.children.Resource;
import com.github._1c_syntax.bsl.mdo.children.StandardAttribute;
import com.github._1c_syntax.bsl.mdo.children.TaskAddressingAttribute;
import com.github._1c_syntax.bsl.mdo.children.WebServiceOperation;
import com.github._1c_syntax.bsl.mdo.children.WebServiceOperationParameter;
import com.github._1c_syntax.bsl.mdo.storage.EmptyFormData;
import com.github._1c_syntax.bsl.mdo.storage.FormData;
import com.github._1c_syntax.bsl.mdo.storage.ManagedFormData;
import com.github._1c_syntax.bsl.reader.MDReader;
import com.github._1c_syntax.bsl.reader.SourcePaths;
import com.github._1c_syntax.bsl.reader.common.context.AbstractReaderContext;
import com.github._1c_syntax.bsl.reader.common.converter.AdditionalIndexesWrapper;
import com.github._1c_syntax.bsl.reader.common.converter.ChildrenWrapper;
import com.github._1c_syntax.bsl.reader.common.converter.DesignerRootWrapper;
import com.github._1c_syntax.bsl.reader.common.xstream.ChildrenLoader;
import com.github._1c_syntax.bsl.reader.common.xstream.ConcurrentQNameMap;
import com.github._1c_syntax.bsl.reader.common.xstream.ExtendXStream;
import com.github._1c_syntax.bsl.reader.designer.converter.DesignerChildrenConverter;
import com.github._1c_syntax.bsl.reader.designer.converter.DesignerConverter;
import com.github._1c_syntax.bsl.reader.designer.converter.PredefinedDataWrapper;
import com.github._1c_syntax.bsl.reader.designer.converter.Unmarshaller;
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

import javax.xml.namespace.QName;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Slf4j
public class DesignerReader implements MDReader {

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

  public DesignerReader(Path path, MDCReadSettings readSettings) {
    this.xstream = createXMLMapper();
    var normalizedPath = path.toAbsolutePath();
    var file = normalizedPath.toFile();
    if (file.isFile() && SourcePaths.DESIGNER_CONFIGURATION_FILE.equals(file.getName())) { // передали сам файл, а не каталог
      var parent = normalizedPath.getParent();
      if (parent == null) {
        throw new IllegalArgumentException(
          "Не удалось определить каталог конфигурации для файла " + normalizedPath);
      }
      this.rootPath = parent;
    } else {
      this.rootPath = path;
    }
    this.readSettings = readSettings;

    if (!readSettings.skipSupport()) {
      var pcbin = parentConfigurationsPath();
      if (pcbin.toFile().exists()) {
        ParseSupportData.read(pcbin);
      }
    }
  }

  @Override
  public ConfigurationSource getConfigurationSource() {
    return ConfigurationSource.DESIGNER;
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
      if (rootPath.equals(folder)) {
        path = mdoPath(folder, type.get(), name);
      } else {
        path = mdoPath(folder, name);
      }
      return read(path);
    }
    return null;
  }

  @Override
  @Nullable
  public FormData readFormData(Path currentPath, String name, MDOType mdoType) {
    var formDataPath = Paths.get(currentPath.getParent().toString(), name, "Ext", "Form.xml");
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
    return formData;
  }

  @Override
  public List<PredefinedValue> readPredefinedData(Path currentPath, String name, MDOType mdoType) {
    var predefinedPath = Paths.get(currentPath.getParent().toString(), name, "Ext", "Predefined.xml");
    if (!predefinedPath.toFile().exists()) {
      return Collections.emptyList();
    }
    var value = read(predefinedPath);
    if (value instanceof PredefinedDataWrapper predefinedDataWrapper) {
      return predefinedDataWrapper.getItems();
    }
    return Collections.emptyList();
  }

  @Override
  public AdditionalIndexesWrapper readAdditionalIndexes(Path currentPath, String name, MDOType mdoType) {
    var additionalIndexesPath = Paths.get(currentPath.getParent().toString(),
      name,
      "Ext",
      "AdditionalIndexes.xml");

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
    if (mdoType == MDOType.COMMAND) {
      return childrenFolder(mdoPath, mdoType);
    } else if (!MDOType.valuesWithoutChildren().contains(mdoType)) {
      return mdoPath.getParent();
    } else {
      return mdoTypeFolderPath(mdoPath);
    }
  }

  @Override
  public Path modulePath(Path folder, String name, ModuleType moduleType) {
    var subdirectory = "Ext";

    if (moduleType == ModuleType.FormModule) {
      subdirectory = Path.of(subdirectory, "Form").toString();
    }

    if (!ModuleType.byMDOType(MDOType.CONFIGURATION).contains(moduleType)) {
      subdirectory = Path.of(name, subdirectory).toString();
    }

    return Paths.get(folder.toString(), subdirectory, moduleType.getFileName());
  }

  @Override
  public Path mdoTypeFolderPath(Path mdoPath) {
    return Paths.get(FilenameUtils.getFullPathNoEndSeparator(mdoPath.toString()));
  }

  @Override
  public String subsystemsNodeName() {
    return "Subsystem";
  }

  @Override
  public void unmarshal(HierarchicalStreamReader reader,
                        UnmarshallingContext context,
                        AbstractReaderContext readerContext) {
    Unmarshaller.unmarshal(reader, context, readerContext);
  }

  private ExtendXStream createXMLMapper() {
    var qNameMap = new ConcurrentQNameMap();
    qNameMap.registerMapping(new QName("http://v8.1c.ru/8.3/xcf/logform", "Form"), ManagedFormData.class);

    var classLoaderReference = new ClassLoaderReference(new CompositeClassLoader());
    var mapper = ExtendXStream.buildMapper(classLoaderReference);

    var xStream = new ExtendXStream(this, qNameMap, classLoaderReference, mapper);
    // необходимо зарегистрировать все используемые классы
    registerClasses(xStream);
    // для каждого типа данных или поля необходимо зарегистрировать конвертер
    ExtendXStream.registerConverters(xStream,
      "com.github._1c_syntax.bsl.reader.designer.converter",
      DesignerConverter.class);

    return xStream;
  }

  private static void registerClasses(XStream xStream) {
    xStream.alias("MetaDataObject", DesignerRootWrapper.class);
    xStream.alias("AccountingFlag", AccountingFlag.class);
    xStream.alias("AddressingAttribute", TaskAddressingAttribute.class);
    xStream.alias("Attribute", ObjectAttribute.class);
    xStream.alias("Dimension", Dimension.class);
    xStream.alias("EnumValue", EnumValue.class);
    xStream.alias("ExchangePlanContent", ExchangePlan.RecordContent.class);
    xStream.alias("ExtDimensionAccountingFlag", ExtDimensionAccountingFlag.class);
    xStream.alias("Column", DocumentJournalColumn.class);
    xStream.alias("Command", ObjectCommand.class);
    xStream.alias("Field", ExternalDataSourceTableField.class);
    xStream.alias("Form", ObjectForm.class);
    xStream.alias("IntegrationServiceChannel", IntegrationServiceChannel.class);
    xStream.alias("Method", HTTPServiceMethod.class);
    xStream.alias("Operation", WebServiceOperation.class);
    xStream.alias("Parameter", WebServiceOperationParameter.class);
    xStream.alias("PredefinedData", PredefinedDataWrapper.class);
    xStream.alias("Recalculation", Recalculation.class);
    xStream.alias("Resource", Resource.class);
    xStream.alias("Table", ExternalDataSourceTable.class);
    xStream.alias("TabularSection", ObjectTabularSection.class);
    xStream.alias("Template", ObjectTemplate.class);
    xStream.alias("URLTemplate", HTTPServiceURLTemplate.class);
    xStream.alias("StandardAttribute", StandardAttribute.class);
    xStream.alias("Cube", ExternalDataSourceCube.class);
    xStream.alias("Function", ExternalDataSourceFunction.class);
    xStream.alias("DimensionTable", ExternalDataSourceCubeDimensionTable.class);
  }

  private Path parentConfigurationsPath() {
    return Paths.get(rootPath.toString(), "Ext", "ParentConfigurations.bin");
  }

  @Override
  public Path standaloneContentPath() {
    return Paths.get(rootPath.toString(), "Ext", "StandaloneConfigurationContent.bin");
  }

  /**
   * Читает состав контейнера из файла конфигурации: полные имена дочерних объектов
   * в порядке их следования в файле
   *
   * @param configurationFile путь к файлу конфигурации
   * @return полные имена дочерних объектов; пусто, если файла нет или в нём нет списка дочерних
   */
  public static List<String> readComposition(Path configurationFile) {
    if (!configurationFile.toFile().exists()) {
      return List.of();
    }
    var loader = new ChildrenLoader<>(new DesignerChildrenConverter(), ChildrenWrapper.class, "MetaDataObject");
    return loader.load(configurationFile).getNames();
  }

  private static Path mdoPath(Path path, MDOType type, String name) {
    return SourcePaths.mdoPath(ConfigurationSource.DESIGNER, path, type, name);
  }

  private static Path mdoPath(Path folder, String name) {
    return SourcePaths.mdoPath(ConfigurationSource.DESIGNER, folder, name);
  }

  private static Path childrenFolder(Path path, MDOType type) {
    return Paths.get(path.getParent().toString(), FilenameUtils.getBaseName(path.toString()), type.groupName());
  }
}
