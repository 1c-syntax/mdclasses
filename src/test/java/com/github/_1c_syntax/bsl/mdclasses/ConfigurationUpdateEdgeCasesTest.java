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

import com.github._1c_syntax.bsl.mdo.Catalog;
import com.github._1c_syntax.bsl.mdo.CommonAttribute;
import com.github._1c_syntax.bsl.mdo.Enum;
import com.github._1c_syntax.bsl.mdo.MD;
import com.github._1c_syntax.bsl.types.MDOType;
import com.github._1c_syntax.bsl.types.MdoReference;
import org.apache.commons.io.file.PathUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Погодовые кейсы механизма обновления модели на уровне контейнера
 * ({@code Configuration.update()} / {@code Configuration.update(Collection)}).
 * <p>
 * Кейсы: (a) переименование объекта — пара {@code DELETED}(старая ссылка) +
 * {@code CREATED}(новая ссылка) в отчёте без ошибок, ссылки зависимых объектов НЕ
 * перепривязываются; последующая мутация нового файла распознаётся {@code update()}
 * (маркеры и маппинг «файл → владелец» перехватываются заново при изменении состава);
 * (b) {@code update(paths)} с неизвестным путём — полное
 * перечитывание дерева: объект создаётся только если файл входит в состав файла
 * конфигурации, иначе изменения нет, но маркеры обновлены; (c) согласованность
 * маркеров — после {@code update(paths)} с мутацией последующий {@code update()}
 * без аргументов даёт пустой отчёт; (d) путь вне корня контейнера — Error в
 * отчёте, модель и метаданные чтения нетронуты; (e) исчезновение файла объекта
 * без изменения состава файла конфигурации — ошибка перечитывания сохраняется
 * (реальная несогласованность); (f) подвешенные маркеры при упавшем
 * перечитывании: битый дескриптор даёт ошибку, маркер не продвигается до битого
 * файла, восстановление файла триггерит перечитывание; (g) явное обновление
 * файла конфигурации не публикует маркеры неповерхших объектов — последующий
 * автоматический {@code update()} обнаруживает правку; (h) исчезновение дескриптора
 * при изменении заголовка — владелец исчезнувшего файла резолвится по прежнему
 * маппингу, перечитывание завершается ошибкой, модель нетронута; (i) расхождение
 * формата исходников (файл формата Designer в EDT-конфигурации) — критическая
 * ошибка, модель нетронута.
 * Мутации ФС — только на копиях фикстур (designer cf / EDT configuration)
 * в {@code @TempDir}.
 */
class ConfigurationUpdateEdgeCasesTest {

  private static final Path DESIGNER_CF_FIXTURE =
    Path.of("src", "test", "resources", "ext", "designer", "mdclasses", "src", "cf");

  private static final Path EDT_CONFIGURATION_FIXTURE =
    Path.of("src", "test", "resources", "ext", "edt", "mdclasses", "configuration");

  // ==================== (a) переименование объекта ====================

  @Test
  void updateOnObjectRenameReportsDeletedAndCreatedPair(@TempDir Path tempDir) throws IOException {
    // given: переименование справочника Справочник1 -> Справочник2: файл объекта,
    // каталог объекта (модули и формы лежат внутри) и запись состава в файле конфигурации
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    var oldEnum = findEnum(configuration);

    var catalogsDir = root.resolve("Catalogs");
    Files.move(catalogsDir.resolve("Справочник1.xml"), catalogsDir.resolve("Справочник2.xml"));
    var objectFile = catalogsDir.resolve("Справочник2.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("Справочник1", "Справочник2"));
    Files.move(catalogsDir.resolve("Справочник1"), catalogsDir.resolve("Справочник2"));
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Catalog>Справочник1</Catalog>", "<Catalog>Справочник2</Catalog>"));

    // when: update() без аргументов — старый файл исчез (маркер не совпал),
    // файл конфигурации изменён (compositionChanged), новые файлы каталога
    // в маркерах отсутствуют и не перебираются
    var report = configuration.update();

    // then: переименование = пара DELETED(старая ссылка) + CREATED(новая ссылка).
    // Порядок в отчёте: CREATED (добавляется при обходе свежего состава),
    // затем DELETED (после обхода), затем RELOADED контейнера (изменён файл конфигурации)
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, "Справочник2"), UpdateReport.Kind.CREATED),
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.DELETED),
      new UpdateReport.Change(MdoReference.create(MDOType.CONFIGURATION, "Конфигурация"), UpdateReport.Kind.RELOADED));

    // и: ошибок нет — старого владельца уже нет в свежем составе файла конфигурации,
    // его файлы не перечитывались: штатное переименование ошибкой не считается
    // (старая половина пары помечается DELETED без чтения файла)
    assertThat(report.hasErrors()).isFalse();

    // и: в модели новый объект под новым именем, старой ссылки больше нет
    assertThat(configuration.findChild(MdoReference.create(MDOType.CATALOG, "Справочник1"))).isEmpty();
    var freshCatalog = configuration.findChild(MdoReference.create(MDOType.CATALOG, "Справочник2"));
    assertThat(freshCatalog).isPresent();
    assertThat(freshCatalog.get()).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.get().getName()).isEqualTo("Справочник2");

    // и: неизменный объект сохраняет идентичность
    assertThat(findEnum(configuration)).isSameAs(oldEnum);

    // и: ссылки зависимых объектов НЕ перепривязываются (осознанное поведение —
    // см. javadoc UpdateReport): общий реквизит продолжает ссылаться
    // на справочник по СТАРОМУ имени
    var commonAttribute = configuration.getCommonAttributes().stream()
      .filter(attribute -> "ОбщийРеквизит1".equals(attribute.getName()))
      .findFirst()
      .orElseThrow();
    assertThat(commonAttribute.getContent())
      .extracting(CommonAttribute.UseContent::getMetadata)
      .contains(MdoReference.create(MDOType.CATALOG, "Справочник1"));
  }

  @Test
  void updateAfterRenameDetectsChangesInNewObjectFile(@TempDir Path tempDir) throws IOException {
    // given: переименование Справочник1 -> Справочник2 — как в кейсе (a)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);

    var catalogsDir = root.resolve("Catalogs");
    Files.move(catalogsDir.resolve("Справочник1.xml"), catalogsDir.resolve("Справочник2.xml"));
    var objectFile = catalogsDir.resolve("Справочник2.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("Справочник1", "Справочник2"));
    Files.move(catalogsDir.resolve("Справочник1"), catalogsDir.resolve("Справочник2"));
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Catalog>Справочник1</Catalog>", "<Catalog>Справочник2</Catalog>"));

    var renameReport = configuration.update();
    assertThat(renameReport.hasErrors()).isFalse();

    // и: файл нового объекта получил маркер и маппинг «файл → владелец»: состав
    // изменился, поэтому маппинг перехватывается заново вместе со всем деревом —
    // иначе следующий update() пройдёт перебором маркеров и пропустит файл
    assertThat(configuration.getSourceState().isCurrent(objectFile)).isTrue();
    assertThat(configuration.getSourceState().ownerOf(objectFile))
      .contains(MdoReference.create(MDOType.CATALOG, "Справочник2"));

    // when: файл нового объекта изменён (атрибут, не влияющий на имя: состав
    // файла конфигурации продолжает указывать на Справочник2)
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));
    var report = configuration.update();

    // then: изменение распознано — новый файл участвует в переборе маркеров
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).contains(
      new UpdateReport.Change(
        MdoReference.create(MDOType.CATALOG, "Справочник2"), UpdateReport.Kind.RELOADED));
  }

  // ==================== (b) update(paths) с неизвестным путём ====================

  @Test
  void updateWithUnknownPathRescansTreeWithoutCreatingObject(@TempDir Path tempDir) throws IOException {
    // given: новый файл внутри корня, НЕ входящий в состав файла конфигурации
    // (состав читается только из дочерних элементов файла конфигурации,
    // поэтому пути нет в маппинге «файл — объект-владелец»)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    var unknownFile = root.resolve("Catalogs").resolve("НовыйОбъект.xml");
    Files.writeString(unknownFile,
      "<MetaDataObject><Catalog><Name>НовыйОбъект</Name></Catalog></MetaDataObject>");

    // when: update(paths) с неизвестным путём — срабатывает полное перечитывание дерева
    var report = configuration.update(List.of(unknownFile));

    // then: фактическое поведение — файл не входит в состав файла конфигурации,
    // поэтому объект НЕ создаётся и изменений нет: отчёт пуст,
    // дети — те же экземпляры (полное перечитывание не ломает модель)
    assertThat(report.isEmpty()).isTrue();
    assertThat(report.getChanges()).isEmpty();
    assertThat(report.getErrors()).isEmpty();
    assertModelUntouched(configuration, childrenBefore);
    assertThat(configuration.findChild(MdoReference.create(MDOType.CATALOG, "НовыйОбъект"))).isEmpty();

    // и: маркеры обновлены — полное перечитывание зафиксировало в том числе новый файл
    assertThat(configuration.getSourceState().getMarkers()).containsKey(unknownFile);
    assertThat(configuration.getSourceState().isCurrent(unknownFile)).isTrue();
    assertThat(configuration.getSourceState().isCurrent(objectFile)).isTrue();

    // и: новый файл не привязан ни к одному объекту (состава не изменился)
    assertThat(configuration.getSourceState().ownerOf(unknownFile)).isEmpty();
  }

  // ==================== (c) согласованность маркеров ====================

  @Test
  void updateNoArgsAfterTrustedUpdateReturnsEmptyReport(@TempDir Path tempDir) throws IOException {
    // given: мутация файла объекта — доверенный список явно передаёт файл
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));

    // when: update(paths) — объект перечитан, маркеры обработанных файлов
    // (объект + файл конфигурации) обновлены через replaceMarkers
    var firstReport = configuration.update(List.of(objectFile));
    assertThat(firstReport.getChanges()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));

    // и: последующий update() без аргументов — все маркеры свежи, работы нет
    var secondReport = configuration.update();

    // then: пустой отчёт — маркеры согласованы с диском
    assertThat(secondReport.isEmpty()).isTrue();
    assertThat(secondReport.getChanges()).isEmpty();
    assertThat(secondReport.getErrors()).isEmpty();

    // и: модель сохраняет состояние после первого обновления (второе update ничего не откатило)
    assertThat(findCatalog(configuration).isHierarchical()).isTrue();
  }

  // ==================== (d) путь вне корня ====================

  @Test
  void updateWithPathOutsideRootReportsErrorAndKeepsModelUntouched(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());
    var stateBefore = configuration.getSourceState();
    var outside = root.resolve("..").resolve("вне.xml");

    // when: путь вне корня контейнера в доверенном списке
    var report = configuration.update(List.of(outside));

    // then: Error в отчёте («Путь вне корня контейнера»), изменений нет;
    // модель нетронута: дети — те же экземпляры
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.path()).isEqualTo(outside);
      assertThat(error.message()).contains("Путь вне корня контейнера");
    });
    assertThat(report.getChanges()).isEmpty();
    assertModelUntouched(configuration, childrenBefore);

    // и: метаданные чтения нетронуты — ошибка прервала обновление до замены SourceState
    assertThat(configuration.getSourceState()).isSameAs(stateBefore);
  }

  // ==================== (e) файл исчез без изменения состава ====================

  @Test
  void updateOnObjectFileGoneWithoutCompositionChangeKeepsReloadError(@TempDir Path tempDir) throws IOException {
    // given: файл объекта исчез с диска, но запись в файле конфигурации сохранена
    // (реальная несогласованность: состав файла конфигурации по-прежнему содержит объект)
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);

    Files.delete(root.resolve("Catalogs").resolve("Справочник1.xml"));

    // when: update() без аргументов — маркер исчезнувшего файла не совпал,
    // файл конфигурации не менялся (compositionChanged == false)
    var report = configuration.update();

    // then: владелец входит в свежий состав — перечитывание выполняется и завершается
    // ошибкой: Error сохраняется (вторая половина контракта фильтра состава:
    // пропускаются только владельцы, вышедшие из состава)
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.mdoReference()).isEqualTo(MdoReference.create(MDOType.CATALOG, "Справочник1"));
      assertThat(error.message()).contains("Не удалось перечитать объект", "Catalog.Справочник1");
    });

    // и: изменений нет — объект не перечитан, но входит в свежий состав,
    // поэтому переиспользован старый экземпляр (не DELETED)
    assertThat(report.getChanges()).isEmpty();

    // и: модель сохраняет старый экземпляр
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
  }

  // ==================== (f) подвешенные маркеры при упавшем перечитывании ====================

  @Test
  void updateKeepsSuspendedMarkerWhenReloadFailed(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    var markerBefore = configuration.getSourceState().markerOf(objectFile);
    assertThat(markerBefore).isNotNull();

    // when: битый XML объекта — перечитывание завершается ошибкой
    Files.writeString(objectFile, "<MetaDataObject>\n\t<Catalog>\n\t\t<Name>Справочник1</Name>");
    var report = configuration.update();

    // then: ошибка в отчёте; маркер ПОДВЕШЕН (прежний), а не продвинут до битого
    // файла: публикация свежего маркера поглотила бы изменение
    assertThat(report.hasErrors()).isTrue();
    assertThat(configuration.getSourceState().markerOf(objectFile)).isEqualTo(markerBefore);
  }

  @Test
  void updateAfterDescriptorRestorationTriggersReload(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    var originalText = Files.readString(objectFile);
    var markerBefore = configuration.getSourceState().markerOf(objectFile);

    // when (1): дескриптор каталога исчез, запись в составе сохранена —
    // перечитывание падает с ошибкой, маркер подвешен
    Files.delete(objectFile);
    var failedReport = configuration.update();

    assertThat(failedReport.hasErrors()).isTrue();
    assertThat(failedReport.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("Не удалось перечитать объект"));
    assertThat(configuration.getSourceState().markerOf(objectFile)).isEqualTo(markerBefore);

    // when (2): файл восстановлен — подвешенный маркер расходится с диском,
    // обновление детектит файл и перечитывает объект
    Files.writeString(objectFile, originalText);
    var report = configuration.update();

    // then: RELOADED без ошибок, маркер свежий
    assertThat(report.hasErrors()).isFalse();
    assertThat(report.getChanges()).containsExactly(
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));
    assertThat(configuration.getSourceState().isCurrent(objectFile)).isTrue();
  }

  @Test
  void updateWithDeletedDescriptorAndChangedHeaderReportsReloadError(@TempDir Path tempDir) throws IOException {
    // given
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");

    // when: дескриптор каталога исчез + изменён заголовок конфигурации
    Files.delete(objectFile);
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Name>Конфигурация</Name>", "<Name>НоваяКонфигурация</Name>"));
    var report = configuration.update();

    // then: владелец исчезнувшего файла резолвится по прежнему маппингу
    // (свежий обход видит только существующие файлы), объект в составе —
    // перечитывание завершается ошибкой, а не молчаливым переиспользованием
    assertThat(report.getErrors()).singleElement().satisfies(error -> {
      assertThat(error.mdoReference()).isEqualTo(MdoReference.create(MDOType.CATALOG, "Справочник1"));
      assertThat(error.message()).contains("Не удалось перечитать объект");
    });

    // и: модель нетронута — дети те же экземпляры (старый каталог сохранён)
    assertModelUntouched(configuration, childrenBefore);
  }

  @Test
  void updateKeepsMarkersForUnreloadedObjectOnExplicitCompositionUpdate(@TempDir Path tempDir) throws IOException {
    // given: изменены каталог и заголовок конфигурации, но в явном списке
    // только файл конфигурации
    var root = copyDesignerFixture(tempDir);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var oldCatalog = findCatalog(configuration);
    assertThat(oldCatalog.isHierarchical()).isFalse();
    var objectFile = root.resolve("Catalogs").resolve("Справочник1.xml");
    Files.writeString(objectFile, Files.readString(objectFile)
      .replace("<Hierarchical>false</Hierarchical>", "<Hierarchical>true</Hierarchical>"));
    var compositionFile = root.resolve("Configuration.xml");
    Files.writeString(compositionFile, Files.readString(compositionFile)
      .replace("<Name>Конфигурация</Name>", "<Name>НоваяКонфигурация</Name>"));
    var objectMarkerBefore = configuration.getSourceState().markerOf(objectFile);

    // when (1): явное обновление только файла конфигурации — каталог
    // не перечитывается (экземпляр переиспользован)
    var firstReport = configuration.update(List.of(compositionFile));

    // then: заголовок свежий, каталог — СТАРЫЙ экземпляр; маркер файла каталога
    // ПОДВЕШЕН (прежний): публикация свежего маркера заблокировала бы обнаружение
    // правки при следующем автоматическом update()
    assertThat(firstReport.hasErrors()).isFalse();
    assertThat(configuration.getName()).isEqualTo("НоваяКонфигурация");
    assertThat(findCatalog(configuration)).isSameAs(oldCatalog);
    assertThat(findCatalog(configuration).isHierarchical()).isFalse();
    assertThat(configuration.getSourceState().markerOf(objectFile)).isEqualTo(objectMarkerBefore);

    // when (2): автоматическое обновление — подвешенный маркер расходится с диском
    var secondReport = configuration.update();

    // then: правка каталога обнаружена и применена
    assertThat(secondReport.hasErrors()).isFalse();
    assertThat(secondReport.getChanges()).contains(
      new UpdateReport.Change(MdoReference.create(MDOType.CATALOG, "Справочник1"), UpdateReport.Kind.RELOADED));
    var freshCatalog = findCatalog(configuration);
    assertThat(freshCatalog).isNotSameAs(oldCatalog);
    assertThat(freshCatalog.isHierarchical()).isTrue();
  }

  // ==================== (i) расхождение формата исходников ====================

  @Test
  void updateRejectsForeignFormatContamination(@TempDir Path tempDir) throws IOException {
    // given: EDT-конфигурация — формат зафиксирован при чтении
    var root = tempDir.resolve("configuration");
    PathUtils.copyDirectory(EDT_CONFIGURATION_FIXTURE, root);
    var configuration = (Configuration) MDClasses.createConfiguration(root, MDCReadSettings.TRACK_CHANGES);
    var childrenBefore = List.copyOf(configuration.getChildren());

    // when: в корень добавлен файл формата Designer — live-детект отдаёт
    // предпочтение Designer, расхождение с зафиксированным форматом
    Files.writeString(root.resolve("Configuration.xml"), "<MetaDataObject/>");
    var report = configuration.update();

    // then: критическая ошибка — расхождение форматов; модель нетронута
    assertThat(report.hasErrors()).isTrue();
    assertThat(report.getErrors()).singleElement().satisfies(error ->
      assertThat(error.message()).contains("не совпадает"));
    assertThat(report.getChanges()).isEmpty();
    assertModelUntouched(configuration, childrenBefore);
  }

  private static Path copyDesignerFixture(Path tempDir) throws IOException {
    var root = tempDir.resolve("cf");
    PathUtils.copyDirectory(DESIGNER_CF_FIXTURE, root);
    return root;
  }

  private static Catalog findCatalog(Configuration configuration) {
    return configuration.getCatalogs().stream()
      .filter(catalog -> "Справочник1".equals(catalog.getName()))
      .findFirst()
      .orElseThrow();
  }

  private static Enum findEnum(Configuration configuration) {
    return configuration.getEnums().stream()
      .filter(anEnum -> "Перечисление1".equals(anEnum.getName()))
      .findFirst()
      .orElseThrow();
  }

  private static void assertModelUntouched(Configuration configuration, List<MD> childrenBefore) {
    assertThat(configuration.getChildren()).hasSize(childrenBefore.size());
    for (var i = 0; i < childrenBefore.size(); i++) {
      assertThat(configuration.getChildren().get(i)).isSameAs(childrenBefore.get(i));
    }
  }
}