package com.euiseon.friger.api;

import com.euiseon.friger.common.type.FoodSourceType;
import com.euiseon.friger.common.type.FreezeType;
import com.euiseon.friger.common.type.StorageType;
import com.euiseon.friger.cooking.CookingForm;
import com.euiseon.friger.cooking.CookingService;
import com.euiseon.friger.history.dao.HistoryDao;
import com.euiseon.friger.history.dto.HistoryEntry;
import com.euiseon.friger.inventory.dao.FoodMasterDao;
import com.euiseon.friger.inventory.dao.QuantityChange;
import com.euiseon.friger.inventory.entity.FoodItem;
import com.euiseon.friger.inventory.entity.FoodMaster;
import com.euiseon.friger.inventory.exception.FoodNotFoundException;
import com.euiseon.friger.inventory.service.FoodCategoryService;
import com.euiseon.friger.inventory.service.FoodMasterService;
import com.euiseon.friger.inventory.service.FoodQuantityService;
import com.euiseon.friger.inventory.service.InventoryService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 화면이 쓰는 서비스만으로 API 응답을 만든다. 별도 조회 SQL이나 계산 규칙을 두지 않는다. */
@Component
public class ApiViewFactory {
    private static final String NO_FREEZE_TYPE = "-";

    private final InventoryService inventory;
    private final FoodMasterService masters;
    private final FoodMasterDao masterDao;
    private final FoodCategoryService categories;
    private final FoodQuantityService quantities;
    private final CookingService cooking;
    private final HistoryDao history;
    private final Clock clock;

    public ApiViewFactory(InventoryService inventory, FoodMasterService masters, FoodMasterDao masterDao,
                          FoodCategoryService categories, FoodQuantityService quantities, CookingService cooking,
                          HistoryDao history, Clock clock) {
        this.inventory = inventory;
        this.masters = masters;
        this.masterDao = masterDao;
        this.categories = categories;
        this.quantities = quantities;
        this.cooking = cooking;
        this.history = history;
        this.clock = clock;
    }

    public ApiViews.Category category(FoodMaster master) {
        return category(master.categoryMajorCode(), master.categoryMinorCode());
    }

    public ApiViews.Category category(String majorCode, String minorCode) {
        var labels = categories.labels(majorCode, minorCode);
        return new ApiViews.Category(majorCode, labels.major(), minorCode, labels.minor(), labels.displayLabel());
    }

    public ApiViews.Master master(FoodMaster master) {
        return new ApiViews.Master(master.masterId(), master.foodName(), master.category(), master.versionNo(),
                category(master));
    }

    /** registrationQuantity는 종료된 구매 항목의 최초 등록 수량이고, 보관 중이면 null이다. */
    public ApiViews.Item item(FoodItem item, FoodMaster master, String registrationQuantity) {
        LocalDate today = LocalDate.now(clock);
        return new ApiViews.Item(
                item.foodId(),
                master.masterId(),
                item.foodName(),
                item.storageType() == null ? null : item.storageType().name(),
                storageLabel(item.storageType()),
                item.category(),
                category(master),
                item.quantityAmount(),
                item.quantityUnit(),
                item.displayQuantity(),
                item.expiredAt(),
                item.sellByAt(),
                item.purchasedAt(),
                item.openedAt(),
                item.frozenAt(),
                item.openingStatus() == null ? null : item.openingStatus().name(),
                item.openingLabel(),
                item.openingConfirmedAt(),
                item.sourceType() == null ? null : item.sourceType().name(),
                sourceLabel(item.sourceType()),
                item.freezeType() == null ? null : item.freezeType().name(),
                freezeLabel(item.freezeType()),
                item.status() == null ? null : item.status().name(),
                item.needsReview(today),
                item.warningPaused(today),
                item.warningPausedForever(),
                item.warningPausedForever() ? null : item.warningPausedUntil(),
                item.memo(),
                item.capacityText(),
                item.sourceMemo(),
                registrationQuantity,
                item.createdAt(),
                item.updatedAt());
    }

    public ApiViews.ItemDetail detail(long id) {
        FoodItem item = inventory.findById(id);
        FoodMaster master = masters.find(masters.masterId(id));
        return new ApiViews.ItemDetail(item(item, master, registrationQuantity(item)), master(master), quantity(item));
    }

    /**
     * 한 구매 항목의 전체 이력. 표시 규칙은 히스토리 화면과 같은 HistoryEntry를 쓰고,
     * 수량을 바꾼 기록에는 상세 화면의 수량 이력과 같은 변화량·잔량·분리 문구를 더한다.
     */
    public ApiViews.HistoryList itemHistory(long id) {
        FoodItem item = inventory.findById(id);
        if (item == null) throw new FoodNotFoundException(id);
        long masterId = masters.masterId(id);
        Map<Long, QuantityChange> quantityChanges = quantities.history(id).stream()
                .collect(Collectors.toMap(QuantityChange::historyId, Function.identity(), (first, second) -> first));
        var quantity = quantity(item);
        List<ApiViews.HistoryEvent> events = history.findForItem(id).stream()
                .map(entry -> historyEvent(entry, quantityChanges.get(entry.historyId()),
                        quantity.cancellable(), quantity.lastHistoryId()))
                .toList();
        return new ApiViews.HistoryList(id, masterId, item.foodName(),
                item.status() == null ? null : item.status().name(), LocalDate.now(clock), quantity, events);
    }

    private ApiViews.HistoryEvent historyEvent(HistoryEntry entry, QuantityChange change,
                                               boolean cancellable, Long lastHistoryId) {
        return new ApiViews.HistoryEvent(
                entry.historyId(),
                entry.actionType() == null ? "MERGE" : entry.actionType().name(),
                entry.actionLabel(),
                entry.createdAt(),
                entry.displayFoodName(),
                entry.homeSummary(),
                entry.quantityText(),
                change == null ? null : change.changeQuantity(),
                change == null ? null : change.remainingQuantity(),
                change == null ? null : change.separationDescription(),
                entry.previousStorageType() == null ? null : entry.previousStorageType().name(),
                storageLabel(entry.previousStorageType()),
                entry.newStorageType() == null ? null : entry.newStorageType().name(),
                storageLabel(entry.newStorageType()),
                entry.detailFields().stream()
                        .map(field -> new ApiViews.HistoryChange(field.label(), field.value())).toList(),
                entry.cookingId(),
                entry.historyId() != null && cancellable && entry.historyId().equals(lastHistoryId),
                entry.isMerge() ? new ApiViews.HistoryMerge(entry.mergedFromName(), entry.mergedIntoName(),
                        entry.mergedTargetId()) : null);
    }

    public ApiViews.Catalog catalog() {
        List<ApiViews.Major> majors = categories.choices().stream()
                .map(major -> new ApiViews.Major(major.code(), major.label(), major.example(), major.requiresMinor(),
                        major.minors().stream()
                                .map(minor -> new ApiViews.Minor(minor.code(), minor.label(), minor.example()))
                                .toList()))
                .toList();
        return new ApiViews.Catalog(majors);
    }

    /** 화면의 재료 선택기와 같은 목록. 분류 이름은 음식 그룹(master)에서 한 번에 읽어 붙인다. */
    public List<ApiViews.CookingChoice> cookingChoices() {
        Map<Long, FoodMaster> byId = masterDao.all().stream()
                .collect(Collectors.toMap(FoodMaster::masterId, Function.identity()));
        return cooking.choices().stream().map(choice -> {
            var item = choice.item();
            var master = byId.get(choice.masterId());
            return new ApiViews.CookingChoice(item.foodId(), choice.masterId(), item.foodName(), item.category(),
                    master == null ? category((String) null, null) : category(master),
                    item.storageType() == null ? null : item.storageType().name(), storageLabel(item.storageType()),
                    item.quantityAmount(), item.quantityUnit(), item.displayQuantity(), choice.version());
        }).toList();
    }

    public ApiViews.CookingDetail cookingDetail(UUID id) {
        var detail = cooking.detail(id);
        var record = detail.record();
        return new ApiViews.CookingDetail(
                new ApiViews.CookingRecord(record.cookingId(), record.resultFoodId(), record.foodName(),
                        record.quantityAmount(), record.originalQuantityAmount(), record.quantityUnit(),
                        record.quantity(), record.cookedAt(), record.versionNo(), record.resultExists(),
                        record.createdAt()),
                detail.ingredients().stream().map(ingredient -> new ApiViews.CookingIngredient(
                        ingredient.foodId(), ingredient.foodName(), ingredient.quantityUnit(), ingredient.usedAmount(),
                        ingredient.used(), ingredient.beforeAmount(), ingredient.afterAmount(),
                        ingredient.before(), ingredient.after(), ingredient.historyId(), ingredient.itemExists()))
                        .toList());
    }

    /** 확인 화면과 같은 미리보기. 저장하지 않고 재고 확인만 한다. */
    public ApiViews.CookingPreview cookingPreview(CookingForm form) {
        var preview = cooking.preview(form);
        return new ApiViews.CookingPreview(preview.name(), form.quantityAmount(), form.quantityUnit(),
                preview.quantity(), form.consumedAmount(), preview.remaining(),
                preview.ingredients().stream().map(ingredient -> new ApiViews.CookingPreviewIngredient(
                        ingredient.item().foodId(), ingredient.item().foodName(), ingredient.version(),
                        ingredient.used(), ingredient.usedText(), ingredient.remaining(), ingredient.remainingText()))
                        .toList());
    }

    private ApiViews.QuantityState quantity(FoodItem item) {
        var preview = quantities.preview(item.foodId());
        var event = preview.event();
        return new ApiViews.QuantityState(preview.version(), preview.cancellable(),
                event == null ? null : event.historyId(), event == null ? null : event.actionType());
    }

    private String registrationQuantity(FoodItem item) {
        if (item.status() != com.euiseon.friger.common.type.FoodStatus.DEPLETED) return null;
        var summary = quantities.endedSummaries(masters.masterId(item.foodId())).get(item.foodId());
        return summary == null ? null : summary.registrationQuantity();
    }

    private static String storageLabel(StorageType storage) {
        return storage == null ? null : StorageType.labels().get(storage);
    }

    private static String sourceLabel(FoodSourceType source) {
        return source == null ? null : switch (source) {
            case PURCHASE -> "장보기";
            case DELIVERY_LEFTOVER -> "배달 잔반";
            case COOKED -> "직접 조리";
            case PARENTS -> "부모님의 은혜";
            case ETC -> "기타";
        };
    }

    private static String freezeLabel(FreezeType freeze) {
        return freeze == null ? null : switch (freeze) {
            case NONE -> NO_FREEZE_TYPE;
            case HOME_FROZEN -> "직접 냉동";
            case COMMERCIAL_FROZEN -> "시판 냉동식품";
        };
    }
}
