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

import com.github._1c_syntax.bsl.mdo.AccountingRegister;
import com.github._1c_syntax.bsl.mdo.AccumulationRegister;
import com.github._1c_syntax.bsl.mdo.Bot;
import com.github._1c_syntax.bsl.mdo.BusinessProcess;
import com.github._1c_syntax.bsl.mdo.CalculationRegister;
import com.github._1c_syntax.bsl.mdo.Catalog;
import com.github._1c_syntax.bsl.mdo.ChartOfAccounts;
import com.github._1c_syntax.bsl.mdo.ChartOfCalculationTypes;
import com.github._1c_syntax.bsl.mdo.ChartOfCharacteristicTypes;
import com.github._1c_syntax.bsl.mdo.CommandGroup;
import com.github._1c_syntax.bsl.mdo.CommonAttribute;
import com.github._1c_syntax.bsl.mdo.CommonCommand;
import com.github._1c_syntax.bsl.mdo.CommonForm;
import com.github._1c_syntax.bsl.mdo.CommonModule;
import com.github._1c_syntax.bsl.mdo.CommonPicture;
import com.github._1c_syntax.bsl.mdo.CommonTemplate;
import com.github._1c_syntax.bsl.mdo.Constant;
import com.github._1c_syntax.bsl.mdo.DataProcessor;
import com.github._1c_syntax.bsl.mdo.DefinedType;
import com.github._1c_syntax.bsl.mdo.Document;
import com.github._1c_syntax.bsl.mdo.DocumentJournal;
import com.github._1c_syntax.bsl.mdo.DocumentNumerator;
import com.github._1c_syntax.bsl.mdo.Enum;
import com.github._1c_syntax.bsl.mdo.EventSubscription;
import com.github._1c_syntax.bsl.mdo.ExchangePlan;
import com.github._1c_syntax.bsl.mdo.ExternalDataSource;
import com.github._1c_syntax.bsl.mdo.FilterCriterion;
import com.github._1c_syntax.bsl.mdo.FunctionalOption;
import com.github._1c_syntax.bsl.mdo.FunctionalOptionsParameter;
import com.github._1c_syntax.bsl.mdo.HTTPService;
import com.github._1c_syntax.bsl.mdo.InformationRegister;
import com.github._1c_syntax.bsl.mdo.IntegrationService;
import com.github._1c_syntax.bsl.mdo.Interface;
import com.github._1c_syntax.bsl.mdo.Language;
import com.github._1c_syntax.bsl.mdo.MD;
import com.github._1c_syntax.bsl.mdo.Module;
import com.github._1c_syntax.bsl.mdo.PaletteColor;
import com.github._1c_syntax.bsl.mdo.Report;
import com.github._1c_syntax.bsl.mdo.Role;
import com.github._1c_syntax.bsl.mdo.ScheduledJob;
import com.github._1c_syntax.bsl.mdo.Sequence;
import com.github._1c_syntax.bsl.mdo.SessionParameter;
import com.github._1c_syntax.bsl.mdo.SettingsStorage;
import com.github._1c_syntax.bsl.mdo.Style;
import com.github._1c_syntax.bsl.mdo.StyleItem;
import com.github._1c_syntax.bsl.mdo.Subsystem;
import com.github._1c_syntax.bsl.mdo.Task;
import com.github._1c_syntax.bsl.mdo.WSReference;
import com.github._1c_syntax.bsl.mdo.WebService;
import com.github._1c_syntax.bsl.mdo.WebSocketClient;
import com.github._1c_syntax.bsl.mdo.XDTOPackage;
import com.github._1c_syntax.bsl.mdo.storage.PlatformIndex;
import com.github._1c_syntax.bsl.mdo.support.ApplicationRunMode;
import com.github._1c_syntax.bsl.mdo.support.DataLockControlMode;
import com.github._1c_syntax.bsl.mdo.support.InterfaceCompatibilityMode;
import com.github._1c_syntax.bsl.mdo.support.ObjectBelonging;
import com.github._1c_syntax.bsl.mdo.support.RoleRight;
import com.github._1c_syntax.bsl.mdo.support.UseMode;
import com.github._1c_syntax.bsl.mdo.support.UsePurposes;
import com.github._1c_syntax.bsl.mdo.utils.LazyLoader;
import com.github._1c_syntax.bsl.support.CompatibilityMode;
import com.github._1c_syntax.bsl.support.SupportVariant;
import com.github._1c_syntax.bsl.types.ConfigurationSource;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import com.github._1c_syntax.bsl.types.ModuleType;
import com.github._1c_syntax.bsl.types.MultiLanguageString;
import com.github._1c_syntax.bsl.types.ScriptVariant;
import com.github._1c_syntax.utils.Lazy;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Builder.Default;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.Singular;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Корневой класс конфигурации 1с
 */
@Getter
@Setter(AccessLevel.PACKAGE)
@Builder(toBuilder = true)
@ToString(of = {"name", "uuid"})
@EqualsAndHashCode(of = {"name", "uuid"})
public class Configuration implements CF {

  /**
   * Пустая конфигурация
   */
  public static final Configuration EMPTY = createEmptyConfiguration();

  private static final List<RoleRight> POSSIBLE_RIGHTS = computePossibleRights();

  /*
   * CF
   */

  @Default
  ConfigurationSource configurationSource = ConfigurationSource.EMPTY;
  @Default
  String uuid = "";
  @Default
  String name = "";
  @Default
  MultiLanguageString synonym = MultiLanguageString.EMPTY;
  @Default
  MdoReference mdoReference = MdoReference.EMPTY;
  @Default
  ObjectBelonging objectBelonging = ObjectBelonging.OWN;
  @Default
  SupportVariant supportVariant = SupportVariant.NONE;
  @Default
  String comment = "";
  @Default
  MdoReference defaultLanguage = MdoReference.EMPTY;
  @Default
  ScriptVariant scriptVariant = ScriptVariant.ENGLISH;
  @Default
  InterfaceCompatibilityMode interfaceCompatibilityMode = InterfaceCompatibilityMode.TAXI;
  @Default
  CompatibilityMode compatibilityMode = new CompatibilityMode();
  @Default
  CompatibilityMode configurationExtensionCompatibilityMode = new CompatibilityMode();
  @Default
  ApplicationRunMode defaultRunMode = ApplicationRunMode.AUTO;
  @Default
  List<Module> modules = Collections.emptyList();
  /** Кэш всех модулей конфигурации; сбрасывается при invalidateCaches() */
  private final Lazy<List<Module>> allModules = new Lazy<>(() -> LazyLoader.computeAllModules(this));

  @Default
  String vendor = "";
  @Default
  String version = "";
  @Singular("addUsePurposes")
  List<UsePurposes> usePurposes;
  /**
   * Состав автономной конфигурации
   */
  @Default
  StandaloneConfigurationContent standaloneContent = StandaloneConfigurationContent.EMPTY;

  @Singular
  List<Subsystem> subsystems;
  @Singular
  List<CommonModule> commonModules;
  @Singular
  List<SessionParameter> sessionParameters;
  @Singular
  List<Role> roles;
  @Singular
  List<CommonAttribute> commonAttributes;
  @Singular
  List<ExchangePlan> exchangePlans;
  @Singular("filterCriterion")
  List<FilterCriterion> filterCriteria;
  @Singular
  List<EventSubscription> eventSubscriptions;
  @Singular
  List<ScheduledJob> scheduledJobs;
  @Singular
  List<Bot> bots;
  @Singular
  List<FunctionalOption> functionalOptions;
  @Singular
  List<FunctionalOptionsParameter> functionalOptionsParameters;
  @Singular
  List<DefinedType> definedTypes;
  @Singular
  List<SettingsStorage> settingsStorages;
  @Singular
  List<CommonForm> commonForms;
  @Singular
  List<CommonCommand> commonCommands;
  @Singular
  List<CommandGroup> commandGroups;
  @Singular
  List<CommonTemplate> commonTemplates;
  @Singular
  List<CommonPicture> commonPictures;
  @Singular("Interface")
  List<Interface> interfaces;
  @Singular
  List<XDTOPackage> xDTOPackages;
  @Singular
  List<WebService> webServices;
  @Singular
  List<WebSocketClient> webSocketClients;
  @Singular
  List<HTTPService> httpServices;
  @Singular
  List<WSReference> wsReferences;
  @Singular
  List<IntegrationService> integrationServices;
  @Singular
  List<StyleItem> styleItems;
  @Singular
  List<PaletteColor> paletteColors;
  @Singular
  List<Style> styles;
  @Singular
  List<Language> languages;
  @Singular
  List<Constant> constants;
  @Singular
  List<Catalog> catalogs;
  @Singular
  List<Document> documents;
  @Singular
  List<DocumentNumerator> documentNumerators;
  @Singular
  List<Sequence> sequences;
  @Singular
  List<DocumentJournal> documentJournals;
  @Singular("Enum")
  List<Enum> enums;
  @Singular
  List<Report> reports;
  @Singular
  List<DataProcessor> dataProcessors;
  @Singular("chartOfCharacteristicTypes")
  List<ChartOfCharacteristicTypes> chartsOfCharacteristicTypes;
  @Singular("chartOfAccounts")
  List<ChartOfAccounts> chartsOfAccounts;
  @Singular("chartOfCalculationTypes")
  List<ChartOfCalculationTypes> chartsOfCalculationTypes;
  @Singular
  List<InformationRegister> informationRegisters;
  @Singular
  List<AccumulationRegister> accumulationRegisters;
  @Singular
  List<AccountingRegister> accountingRegisters;
  @Singular
  List<CalculationRegister> calculationRegisters;
  @Singular
  List<BusinessProcess> businessProcesses;
  @Singular
  List<Task> tasks;
  @Singular
  List<ExternalDataSource> externalDataSources;

  @Singular
  List<MD> children;

  /** Кэш плоского списка всех дочерних объектов по иерархии вниз; сбрасывается при invalidateCaches() */
  private final Lazy<List<MD>> plainChildren = new Lazy<>(() -> LazyLoader.computePlainChildren(this));

  /** Кэш соответствия пути к модулю его типу; сбрасывается при invalidateCaches() */
  private final Lazy<Map<URI, ModuleType>> modulesByType =
    new Lazy<>(() -> LazyLoader.computeModulesByType(this));

  /** Кэш соответствия пути к модулю к нему самому; сбрасывается при invalidateCaches() */
  private final Lazy<Map<URI, Module>> modulesByURI = new Lazy<>(() -> LazyLoader.computeModulesByURI(this));

  /** Кэш соответствия пути файла модуля ссылке его владельца; сбрасывается при invalidateCaches() */
  private final Lazy<Map<URI, MD>> modulesByObject = new Lazy<>(() -> LazyLoader.computeModulesByObject(this));

  /** Кэш соответствия имени общего модуля к нему самому; сбрасывается при invalidateCaches() */
  private final Lazy<Map<String, CommonModule>> commonModulesByName =
    new Lazy<>(() -> LazyLoader.computeCommonModulesByName(this));

  /** Кэш соответствия ссылки на дочерний объект ему самому; сбрасывается при invalidateCaches() */
  private final Lazy<Map<MdoReference, MD>> childrenByMdoRef =
    new Lazy<>(() -> LazyLoader.computeChildrenByMdoRef(this));

  /** Кэш соответствия ссылок на объекты метаданных к списку их индексов; сбрасывается при invalidateCaches() */
  private final Lazy<Map<MdoReference, List<PlatformIndex>>> indexesByMdoRef =
    new Lazy<>(() -> LazyLoader.computeIndexes(this));

  /*
   * Свои атрибуты
   */

  /**
   * Режим управления блокировкой данных
   */
  @Default
  DataLockControlMode dataLockControlMode = DataLockControlMode.AUTOMATIC;

  /**
   * Режим автонумерации объектов
   */
  @Default
  String objectAutonumerationMode = "";

  /**
   * Режим использования модальных окон
   */
  @Default
  UseMode modalityUseMode = UseMode.USE;

  /**
   * Режим использования синхронных вызовов
   */
  @Default
  UseMode synchronousExtensionAndAddInCallUseMode = UseMode.USE_WITH_WARNINGS;

  /**
   * Режим использования синхронных вызовов для платформенных объектов и расширений
   */
  @Default
  UseMode synchronousPlatformExtensionAndAddInCallUseMode = UseMode.USE;

  /**
   * Использовать управляемые формы в обычном приложении
   */
  boolean useManagedFormInOrdinaryApplication;

  /**
   * Использовать обычные формы в управляемом приложении
   */
  boolean useOrdinaryFormInManagedApplication;

  /**
   * Информация о копирайте на разных языках
   */
  @Default
  MultiLanguageString copyrights = MultiLanguageString.EMPTY;

  /**
   * Детальная информация о конфигурации, на разных языках
   */
  @Default
  MultiLanguageString detailedInformation = MultiLanguageString.EMPTY;

  /**
   * Краткая информация о конфигурации, на разных языках
   */
  @Default
  MultiLanguageString briefInformation = MultiLanguageString.EMPTY;

  /**
   * Ссылка на основную форму констант
   */
  @Default
  MdoReference defaultConstantsForm = MdoReference.EMPTY;

  /**
   * Ссылка на основную форму отчёта
   */
  @Default
  MdoReference defaultReportForm = MdoReference.EMPTY;

  /**
   * Ссылка на основную форму варианта отчёта
   */
  @Default
  MdoReference defaultReportVariantForm = MdoReference.EMPTY;

  /**
   * Ссылка на основную форму настроек отчёта
   */
  @Default
  MdoReference defaultReportSettingsForm = MdoReference.EMPTY;

  /**
   * Ссылка на основную форму настроек динамического списка
   */
  @Default
  MdoReference defaultDynamicListSettingsForm = MdoReference.EMPTY;

  /**
   * Ссылка на основную форму поиска
   */
  @Default
  MdoReference defaultSearchForm = MdoReference.EMPTY;

  /**
   * Ссылка на основную форму истории изменений истории данных
   */
  @Default
  MdoReference defaultDataHistoryChangeHistoryForm = MdoReference.EMPTY;

  /**
   * Ссылка на основную форму данных версии истории данных
   */
  @Default
  MdoReference defaultDataHistoryVersionDataForm = MdoReference.EMPTY;

  /**
   * Ссылка на основную форму различий версий истории данных
   */
  @Default
  MdoReference defaultDataHistoryVersionDifferencesForm = MdoReference.EMPTY;

  /**
   * Ссылка на основную форму выбора пользователей системы взаимодействия
   */
  @Default
  MdoReference defaultCollaborationSystemUsersChoiceForm = MdoReference.EMPTY;

  /**
   * Ссылка на дополнительную форму отчёта
   */
  @Default
  MdoReference auxiliaryDefaultReportForm = MdoReference.EMPTY;

  /**
   * Ссылка на дополнительную форму варианта отчёта
   */
  @Default
  MdoReference auxiliaryDefaultReportVariantForm = MdoReference.EMPTY;

  /**
   * Ссылка на дополнительную форму настроек отчёта
   */
  @Default
  MdoReference auxiliaryDefaultReportSettingsForm = MdoReference.EMPTY;

  /**
   * Ссылка на дополнительную форму настроек динамического списка
   */
  @Default
  MdoReference auxiliaryDefaultDynamicListSettingsForm = MdoReference.EMPTY;

  /**
   * Ссылка на дополнительную форму истории изменений истории данных
   */
  @Default
  MdoReference auxiliaryDefaultDataHistoryChangeHistoryForm = MdoReference.EMPTY;

  /**
   * Ссылка на дополнительную форму данных версии истории данных
   */
  @Default
  MdoReference auxiliaryDefaultDataHistoryVersionDataForm = MdoReference.EMPTY;

  /**
   * Ссылка на дополнительную форму различий версий истории данных
   */
  @Default
  MdoReference auxiliaryDefaultDataHistoryVersionDifferencesForm = MdoReference.EMPTY;

  /**
   * Ссылка на дополнительную форму выбора пользователей системы взаимодействия
   */
  @Default
  MdoReference auxiliaryDefaultCollaborationSystemUsersChoiceForm = MdoReference.EMPTY;

  /**
   * Метаданные чтения: маркеры файлов и маппинг «файл → объект-владелец».
   * Не данные модели — из сериализации исключено.
   */
  @Getter(AccessLevel.PACKAGE)
  SourceState sourceState;

  /**
   * Возвращает перечень возможных прав доступа
   */
  public static List<RoleRight> possibleRights() {
    return POSSIBLE_RIGHTS;
  }

  /**
   * Принудительно обновляет модель в обход детекта по маркерам: всё дерево
   * исходников перечитывается целиком. Страховка от ложного пропуска маркера
   * mtime+size (смена содержимого при сохранении размера и времени модификации).
   * Идентичность контейнера сохраняется, потокобезопасность не гарантируется.
   *
   * @return отчёт об обновлении
   */
  @Override
  public UpdateReport forceUpdate() {
    return UpdateEngine.forceUpdate(sourceState, getMdoReference(), this::update);
  }

  /**
   * Возвращает все модули конфигурации
   */
  @Override
  public List<Module> getAllModules() {
    return allModules.getOrCompute();
  }

  /**
   * Возвращает плоский список всех дочерних объектов по иерархии вниз
   */
  @Override
  public List<MD> getPlainChildren() {
    return plainChildren.getOrCompute();
  }

  /**
   * Возвращает соответствие пути к модулю его типу
   */
  public Map<URI, ModuleType> getModulesByType() {
    return modulesByType.getOrCompute();
  }

  /**
   * Возвращает соответствие пути к модулю к нему самому
   */
  public Map<URI, Module> getModulesByURI() {
    return modulesByURI.getOrCompute();
  }

  /**
   * Возвращает соответствие пути файла модуля ссылке его владельца
   */
  public Map<URI, MD> getModulesByObject() {
    return modulesByObject.getOrCompute();
  }

  /**
   * Возвращает соответствие имени общего модуля к нему самому
   */
  public Map<String, CommonModule> getCommonModulesByName() {
    return commonModulesByName.getOrCompute();
  }

  /**
   * Возвращает соответствие ссылки на дочерний объект ему самому
   */
  public Map<MdoReference, MD> getChildrenByMdoRef() {
    return childrenByMdoRef.getOrCompute();
  }

  /**
   * Возвращает соответствие ссылок на объекты метаданных к списку их индексов
   */
  public Map<MdoReference, List<PlatformIndex>> getIndexesByMdoRef() {
    return indexesByMdoRef.getOrCompute();
  }

  /**
   * Сбрасывает все кэши вычисляемых представлений: следующее обращение
   * пересчитает значения от текущего состояния модели.
   */
  void invalidateCaches() {
    allModules.clear();
    plainChildren.clear();
    modulesByType.clear();
    modulesByURI.clear();
    modulesByObject.clear();
    commonModulesByName.clear();
    childrenByMdoRef.clear();
    indexesByMdoRef.clear();
  }

  /**
   * Обновление списков дочерних элементов свежим составом.
   */
  void replaceChildren(List<MD> freshChildren, Map<MDOType, List<MD>> freshByType) {
    subsystems = castList(freshByType.get(MDOType.SUBSYSTEM));
    commonModules = castList(freshByType.get(MDOType.COMMON_MODULE));
    sessionParameters = castList(freshByType.get(MDOType.SESSION_PARAMETER));
    roles = castList(freshByType.get(MDOType.ROLE));
    commonAttributes = castList(freshByType.get(MDOType.COMMON_ATTRIBUTE));
    exchangePlans = castList(freshByType.get(MDOType.EXCHANGE_PLAN));
    filterCriteria = castList(freshByType.get(MDOType.FILTER_CRITERION));
    eventSubscriptions = castList(freshByType.get(MDOType.EVENT_SUBSCRIPTION));
    scheduledJobs = castList(freshByType.get(MDOType.SCHEDULED_JOB));
    bots = castList(freshByType.get(MDOType.BOT));
    functionalOptions = castList(freshByType.get(MDOType.FUNCTIONAL_OPTION));
    functionalOptionsParameters = castList(freshByType.get(MDOType.FUNCTIONAL_OPTIONS_PARAMETER));
    definedTypes = castList(freshByType.get(MDOType.DEFINED_TYPE));
    settingsStorages = castList(freshByType.get(MDOType.SETTINGS_STORAGE));
    commonForms = castList(freshByType.get(MDOType.COMMON_FORM));
    commonCommands = castList(freshByType.get(MDOType.COMMON_COMMAND));
    commandGroups = castList(freshByType.get(MDOType.COMMAND_GROUP));
    commonTemplates = castList(freshByType.get(MDOType.COMMON_TEMPLATE));
    commonPictures = castList(freshByType.get(MDOType.COMMON_PICTURE));
    interfaces = castList(freshByType.get(MDOType.INTERFACE));
    xDTOPackages = castList(freshByType.get(MDOType.XDTO_PACKAGE));
    webServices = castList(freshByType.get(MDOType.WEB_SERVICE));
    webSocketClients = castList(freshByType.get(MDOType.WEB_SOCKET_CLIENT));
    httpServices = castList(freshByType.get(MDOType.HTTP_SERVICE));
    wsReferences = castList(freshByType.get(MDOType.WS_REFERENCE));
    integrationServices = castList(freshByType.get(MDOType.INTEGRATION_SERVICE));
    styleItems = castList(freshByType.get(MDOType.STYLE_ITEM));
    paletteColors = castList(freshByType.get(MDOType.PALETTE_COLOR));
    styles = castList(freshByType.get(MDOType.STYLE));
    languages = castList(freshByType.get(MDOType.LANGUAGE));
    constants = castList(freshByType.get(MDOType.CONSTANT));
    catalogs = castList(freshByType.get(MDOType.CATALOG));
    documents = castList(freshByType.get(MDOType.DOCUMENT));
    documentNumerators = castList(freshByType.get(MDOType.DOCUMENT_NUMERATOR));
    sequences = castList(freshByType.get(MDOType.SEQUENCE));
    documentJournals = castList(freshByType.get(MDOType.DOCUMENT_JOURNAL));
    enums = castList(freshByType.get(MDOType.ENUM));
    reports = castList(freshByType.get(MDOType.REPORT));
    dataProcessors = castList(freshByType.get(MDOType.DATA_PROCESSOR));
    chartsOfCharacteristicTypes = castList(freshByType.get(MDOType.CHART_OF_CHARACTERISTIC_TYPES));
    chartsOfAccounts = castList(freshByType.get(MDOType.CHART_OF_ACCOUNTS));
    chartsOfCalculationTypes = castList(freshByType.get(MDOType.CHART_OF_CALCULATION_TYPES));
    informationRegisters = castList(freshByType.get(MDOType.INFORMATION_REGISTER));
    accumulationRegisters = castList(freshByType.get(MDOType.ACCUMULATION_REGISTER));
    accountingRegisters = castList(freshByType.get(MDOType.ACCOUNTING_REGISTER));
    calculationRegisters = castList(freshByType.get(MDOType.CALCULATION_REGISTER));
    businessProcesses = castList(freshByType.get(MDOType.BUSINESS_PROCESS));
    tasks = castList(freshByType.get(MDOType.TASK));
    externalDataSources = castList(freshByType.get(MDOType.EXTERNAL_DATA_SOURCE));
    this.children = List.copyOf(freshChildren);
  }

  /**
   * Копирование реквизитов контейнера из свежепрочитанного файла описания.
   */
  void copyHeaderFrom(Configuration fresh) {
    this.configurationSource = fresh.configurationSource;
    this.uuid = fresh.uuid;
    this.name = fresh.name;
    this.synonym = fresh.synonym;
    this.mdoReference = fresh.mdoReference;
    this.objectBelonging = fresh.objectBelonging;
    this.supportVariant = fresh.supportVariant;
    this.comment = fresh.comment;
    this.defaultLanguage = fresh.defaultLanguage;
    this.scriptVariant = fresh.scriptVariant;
    this.interfaceCompatibilityMode = fresh.interfaceCompatibilityMode;
    this.compatibilityMode = fresh.compatibilityMode;
    this.configurationExtensionCompatibilityMode = fresh.configurationExtensionCompatibilityMode;
    this.defaultRunMode = fresh.defaultRunMode;
    this.vendor = fresh.vendor;
    this.version = fresh.version;
    this.usePurposes = fresh.usePurposes;
    this.standaloneContent = fresh.standaloneContent;
    // Свои атрибуты
    this.dataLockControlMode = fresh.dataLockControlMode;
    this.objectAutonumerationMode = fresh.objectAutonumerationMode;
    this.modalityUseMode = fresh.modalityUseMode;
    this.synchronousExtensionAndAddInCallUseMode = fresh.synchronousExtensionAndAddInCallUseMode;
    this.synchronousPlatformExtensionAndAddInCallUseMode = fresh.synchronousPlatformExtensionAndAddInCallUseMode;
    this.useManagedFormInOrdinaryApplication = fresh.useManagedFormInOrdinaryApplication;
    this.useOrdinaryFormInManagedApplication = fresh.useOrdinaryFormInManagedApplication;
    this.copyrights = fresh.copyrights;
    this.detailedInformation = fresh.detailedInformation;
    this.briefInformation = fresh.briefInformation;
    this.defaultConstantsForm = fresh.defaultConstantsForm;
    this.defaultReportForm = fresh.defaultReportForm;
    this.defaultReportVariantForm = fresh.defaultReportVariantForm;
    this.defaultReportSettingsForm = fresh.defaultReportSettingsForm;
    this.defaultDynamicListSettingsForm = fresh.defaultDynamicListSettingsForm;
    this.defaultSearchForm = fresh.defaultSearchForm;
    this.defaultDataHistoryChangeHistoryForm = fresh.defaultDataHistoryChangeHistoryForm;
    this.defaultDataHistoryVersionDataForm = fresh.defaultDataHistoryVersionDataForm;
    this.defaultDataHistoryVersionDifferencesForm = fresh.defaultDataHistoryVersionDifferencesForm;
    this.defaultCollaborationSystemUsersChoiceForm = fresh.defaultCollaborationSystemUsersChoiceForm;
    this.auxiliaryDefaultReportForm = fresh.auxiliaryDefaultReportForm;
    this.auxiliaryDefaultReportVariantForm = fresh.auxiliaryDefaultReportVariantForm;
    this.auxiliaryDefaultReportSettingsForm = fresh.auxiliaryDefaultReportSettingsForm;
    this.auxiliaryDefaultDynamicListSettingsForm = fresh.auxiliaryDefaultDynamicListSettingsForm;
    this.auxiliaryDefaultDataHistoryChangeHistoryForm = fresh.auxiliaryDefaultDataHistoryChangeHistoryForm;
    this.auxiliaryDefaultDataHistoryVersionDataForm = fresh.auxiliaryDefaultDataHistoryVersionDataForm;
    this.auxiliaryDefaultDataHistoryVersionDifferencesForm = fresh.auxiliaryDefaultDataHistoryVersionDifferencesForm;
    this.auxiliaryDefaultCollaborationSystemUsersChoiceForm = fresh.auxiliaryDefaultCollaborationSystemUsersChoiceForm;
    // список модулей контейнера: refreshed-чтение перечитывает модули с диска,
    // старый список иначе переживает обновление (invalidateCaches перестраивает
    // lookup-кэши из устаревшего списка)
    this.modules = fresh.modules;
  }

  private static Configuration createEmptyConfiguration() {
    var emptyString = "empty";

    return Configuration.builder()
      .configurationSource(ConfigurationSource.EMPTY)
      .name(emptyString)
      .uuid(emptyString)
      .build();
  }

  private static List<RoleRight> computePossibleRights() {
    return List.of(
      RoleRight.ADMINISTRATION,
      RoleRight.DATA_ADMINISTRATION,
      RoleRight.UPDATE_DATA_BASE_CONFIGURATION,
      RoleRight.EXCLUSIVE_MODE,
      RoleRight.ACTIVE_USERS,
      RoleRight.EVENT_LOG,
      RoleRight.THIN_CLIENT,
      RoleRight.WEB_CLIENT,
      RoleRight.MOBILE_CLIENT,
      RoleRight.THICK_CLIENT,
      RoleRight.EXTERNAL_CONNECTION,
      RoleRight.AUTOMATION,
      RoleRight.TECHNICAL_SPECIALIST_MODE,
      RoleRight.COLLABORATION_SYSTEM_INFO_BASE_REGISTRATION,
      RoleRight.MAIN_WINDOW_MODE_EMBEDDED_WORKPLACE,
      RoleRight.MAIN_WINDOW_MODE_KIOSK,
      RoleRight.MAIN_WINDOW_MODE_NORMAL,
      RoleRight.MAIN_WINDOW_MODE_FULLSCREEN_WORKPLACE,
      RoleRight.MAIN_WINDOW_MODE_WORKPLACE,
      RoleRight.ANALYTICS_SYSTEM_CLIENT,
      RoleRight.EXCLUSIVE_MODE_TERMINATION_AT_SESSION_START,
      RoleRight.SAVE_USER_DATA,
      RoleRight.CONFIGURATION_EXTENSIONS_ADMINISTRATION,
      RoleRight.INTERACTIVE_OPEN_EXT_DATA_PROCESSORS,
      RoleRight.INTERACTIVE_OPEN_EXT_REPORTS,
      RoleRight.OUTPUT
    );
  }

  @SuppressWarnings("unchecked")
  private static <T> List<T> castList(@Nullable List<MD> source) {
    if (source == null) {
      return List.of();
    }
    return Collections.unmodifiableList((List<T>) source);
  }
}
