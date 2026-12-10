package com.euiseon.friger.api;

import com.euiseon.friger.common.type.FoodStatus;
import com.euiseon.friger.common.type.StorageType;
import com.euiseon.friger.inventory.controller.FoodFormValidation;
import com.euiseon.friger.inventory.dao.FoodDeleteDao;
import com.euiseon.friger.inventory.dao.FoodMasterDao;
import com.euiseon.friger.inventory.dto.FoodCreateForm;
import com.euiseon.friger.inventory.entity.FoodItem;
import com.euiseon.friger.inventory.exception.FoodNotFoundException;
import com.euiseon.friger.inventory.exception.InvalidFoodException;
import com.euiseon.friger.inventory.service.FoodCategoryService;
import com.euiseon.friger.inventory.service.FoodDeleteService;
import com.euiseon.friger.inventory.service.FoodMasterService;
import com.euiseon.friger.inventory.service.FoodQuantityService;
import com.euiseon.friger.inventory.service.FoodRegistrationService;
import com.euiseon.friger.inventory.service.InventoryService;
import com.euiseon.friger.inventory.service.ItemEditService;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 재고 화면이 하는 일을 JSON으로 노출한다. 새 기능이 아니라 화면과 같은 서비스를 그대로 호출하므로
 * 분류 필수 규칙, 수량 분리, 소유권, 영수증(중복 요청) 처리는 화면과 동일하게 동작한다.
 */
@RestController
@RequestMapping("/api/v1")
public class ApiInventoryController {
    private static final String API_ROOT = "/api/v1";

    private final InventoryService inventory;
    private final FoodMasterService masters;
    private final FoodCategoryService categories;
    private final FoodRegistrationService registrations;
    private final FoodQuantityService quantities;
    private final ItemEditService edits;
    private final FoodDeleteService deletes;
    private final FoodDeleteDao deleteDao;
    private final FoodMasterDao masterDao;
    private final FoodFormValidation formValidation;
    private final ApiViewFactory views;
    private final Clock clock;

    public ApiInventoryController(InventoryService inventory, FoodMasterService masters, FoodCategoryService categories,
                                  FoodRegistrationService registrations, FoodQuantityService quantities,
                                  ItemEditService edits, FoodDeleteService deletes, FoodDeleteDao deleteDao,
                                  FoodMasterDao masterDao, FoodFormValidation formValidation, ApiViewFactory views,
                                  Clock clock) {
        this.inventory = inventory;
        this.masters = masters;
        this.categories = categories;
        this.registrations = registrations;
        this.quantities = quantities;
        this.edits = edits;
        this.deletes = deletes;
        this.deleteDao = deleteDao;
        this.masterDao = masterDao;
        this.formValidation = formValidation;
        this.views = views;
        this.clock = clock;
    }

    /** 보관 중(또는 ended=true면 종료) 구매 항목 목록과 요약. 화면 목록과 같은 필터 규칙을 쓴다. */
    @GetMapping("/inventory")
    public ApiViews.ItemList inventory(@RequestParam(required = false) StorageType storage,
                                       @RequestParam(defaultValue = "false") boolean warning,
                                       @RequestParam(defaultValue = "false") boolean ended) {
        LocalDate today = LocalDate.now(clock);
        var groups = masters.groups(null, ended);
        var registrationQuantities = ended
                ? quantities.endedRegistrationQuantities() : Map.<Long, String>of();
        List<ApiViews.Item> items = new ArrayList<>();
        Map<String, Integer> byStorage = new LinkedHashMap<>();
        int totalItems = 0;
        int warningItems = 0;
        int masterCount = 0;
        for (var group : groups) {
            totalItems += group.items().size();
            warningItems += (int) group.items().stream().filter(item -> item.needsReview(today)).count();
            // 종료 목록에서는 화면과 같이 보관 위치·경고 필터를 쓰지 않는다.
            var kept = group.items().stream()
                    .filter(item -> ended || storage == null || item.storageType() == storage)
                    .filter(item -> ended || !warning || item.needsReview(today))
                    .toList();
            if (kept.isEmpty()) continue;
            masterCount++;
            for (var item : kept) {
                items.add(views.item(item, group.master(), registrationQuantities.get(item.foodId())));
                byStorage.merge(item.storageType().name(), 1, Integer::sum);
            }
        }
        var filters = new ApiViews.Filters(ended || storage == null ? null : storage.name(), !ended && warning, ended);
        var summary = new ApiViews.Summary(items.size(), masterCount, totalItems, warningItems, byStorage);
        return new ApiViews.ItemList(today, filters, summary, items);
    }

    @GetMapping("/inventory/{id}")
    public ApiViews.ItemDetail item(@PathVariable long id) {
        return views.detail(id);
    }

    /**
     * 구매 항목 한 건의 전체 이력(등록·수정·소비·폐기·취소·분리·요리·병합)을 최신 순으로 준다.
     * 종료(DEPLETED)된 항목도 같은 경로로 확인할 수 있다.
     */
    @GetMapping("/inventory/{id}/history")
    public ApiViews.HistoryList history(@PathVariable long id) {
        return views.itemHistory(id);
    }

    /** 새 음식 등록 또는 기존 음식(masterId)에 추가 구매. */
    @PostMapping("/inventory")
    public ResponseEntity<ApiViews.ItemDetail> create(@RequestBody ApiRequests.RegisterRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        Map<String, String> errors = new LinkedHashMap<>();
        FoodCreateForm form = request.toForm(errors);
        if (!errors.isEmpty()) throw new InvalidFoodException(errors);
        validate(form, errors);
        if (!errors.isEmpty()) throw new InvalidFoodException(errors);

        Long masterId = request.masterId();
        if (masterId != null) requireMasterVersion(masterId, request.masterVersion());
        String majorCode = clean(request.categoryMajorCode());
        String minorCode = categories.normalizeMinor(majorCode, request.categoryMinorCode());

        UUID token = ApiRequests.idempotencyKey(idempotencyKey);
        boolean replayed = registrations.completedCategorizedRequest(
                form, masterId, request.masterVersion(), majorCode, minorCode, token);
        long id = registrations.createCategorized(form, masterId, request.masterVersion(), majorCode, minorCode, token);
        var detail = views.detail(id);
        return replayed ? ResponseEntity.ok(detail)
                : ResponseEntity.created(URI.create(API_ROOT + "/inventory/" + id)).body(detail);
    }

    /**
     * 부분 수정. 보내지 않은 필드는 지금 값을 유지하고, expectedUpdatedAt은 필수다.
     * editMode=partial이면 수량을 현재보다 적게 나눠 새 구매 항목으로 옮기고,
     * merge=true와 mergeTargetId·mergeTargetVersion을 주면 다른 음식 그룹으로 합친다.
     */
    @PatchMapping("/inventory/{id}")
    public ApiViews.PatchResult edit(@PathVariable long id, @RequestBody ApiRequests.PatchRequest request) {
        FoodItem before = inventory.findById(id);
        if (before.status() != FoodStatus.ACTIVE)
            throw new ApiException(HttpStatus.CONFLICT, "NOT_EDITABLE", "보관 중인 음식만 수정할 수 있어.");
        OffsetDateTime expected = expectedUpdatedAt(request.expectedUpdatedAt());
        if (!before.updatedAt().isEqual(expected))
            throw new ApiException(HttpStatus.CONFLICT, "STALE_ITEM",
                    "다른 곳에서 음식 정보가 바뀌었어. 상세를 다시 확인하고 최신 item.updatedAt으로 요청해줘.");

        Map<String, String> errors = new LinkedHashMap<>();
        FoodCreateForm form = request.applyTo(FoodCreateForm.from(before, LocalDate.now(clock)), errors);
        if (!errors.isEmpty()) throw new InvalidFoodException(errors);
        validate(form, errors);
        if (!errors.isEmpty()) throw new InvalidFoodException(errors);

        var master = masters.find(masters.masterId(id));
        String majorCode = clean(request.categoryMajorCode() == null ? master.categoryMajorCode() : request.categoryMajorCode());
        String minorCode = request.categoryMinorCode() == null ? master.categoryMinorCode() : request.categoryMinorCode();
        minorCode = categories.normalizeMinor(majorCode, minorCode);

        String mode = request.editMode() == null ? "all" : request.editMode().strip();
        boolean merge = Boolean.TRUE.equals(request.merge());
        long edited = edits.save(id, form, expected, mode, merge,
                request.mergeTargetId(), request.mergeTargetVersion(), majorCode, minorCode);
        FoodItem after = inventory.findById(edited);
        boolean changed = edited != id || !after.updatedAt().isEqual(before.updatedAt());
        return new ApiViews.PatchResult(changed, views.detail(edited));
    }

    /** 소비·폐기·취소. version은 상세 응답의 quantity.version이며, 취소는 historyId가 필요하다. */
    @PostMapping("/inventory/{id}/quantity")
    public ApiViews.QuantityResult changeQuantity(@PathVariable long id,
            @RequestBody ApiRequests.QuantityRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        Map<String, String> errors = new LinkedHashMap<>();
        var action = request.parseAction(errors);
        if (!errors.isEmpty()) throw new InvalidFoodException(errors);
        if (request.version() == null)
            throw new InvalidFoodException(Map.of("version", "version이 필요해. 상세 응답의 quantity.version을 보내줘."));

        var before = quantities.preview(id);
        if (before.version() != request.version())
            throw new ApiException(HttpStatus.CONFLICT, "STALE_ITEM",
                    "음식 정보가 바뀌었어. 상세에서 최신 내용을 다시 확인해줘.");
        Long lastHistoryId = before.event() == null ? null : before.event().historyId();
        if (action == FoodQuantityService.Action.CANCEL
                && (!before.cancellable() || !Objects.equals(request.historyId(), lastHistoryId)))
            throw new ApiException(HttpStatus.CONFLICT, "NOT_CANCELLABLE",
                    "이후 수량이나 보관 정보가 변경되었거나 이미 취소된 처리야. 취소할 수 없어.");

        var remainingOpening = request.remainingOpening(errors);
        var openedAt = request.openedAt(errors);
        if (!errors.isEmpty()) throw new InvalidFoodException(errors);

        long historyId = quantities.apply(id, action, request.version(), request.historyId(),
                ApiRequests.idempotencyKey(idempotencyKey), request.quantity(), remainingOpening, openedAt,
                request.openedQuantity(), request.openingMode());
        var after = quantities.preview(id);
        var event = after.event();
        return new ApiViews.QuantityResult(historyId, action.name(), after.item().displayQuantity(),
                event == null ? null : event.separatedFoodId(), views.detail(id));
    }

    /**
     * 구매 항목 삭제. 화면과 같은 물리 삭제이며 이력도 함께 지운다.
     * deleteMaster를 주지 않으면 이 항목이 그룹의 마지막일 때 음식 그룹도 지운다.
     */
    @DeleteMapping("/inventory/{id}")
    public ApiViews.DeleteResult delete(@PathVariable long id,
            @RequestParam(required = false) Boolean deleteMaster,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        FoodItem item = inventory.findById(id);
        long masterId = masters.masterId(id);
        var master = masters.find(masterId);
        Long version = deleteDao.targets(masterId).stream()
                .filter(target -> target.foodId() == id)
                .map(FoodDeleteDao.Target::versionNo)
                .findFirst().orElse(null);
        if (version == null) throw new FoodNotFoundException(id);
        int itemCount = masterDao.countItems(masterId);
        boolean removeGroup = deleteMaster != null ? deleteMaster : itemCount == 1;
        if (removeGroup && itemCount > 1)
            throw new ApiException(HttpStatus.CONFLICT, "GROUP_NOT_EMPTY",
                    "음식 그룹에 다른 구매 항목이 남아 있어. deleteMaster=false로 다시 요청해줘.");
        var result = deletes.delete(new FoodDeleteService.Command(masterId, master.versionNo(),
                List.of(id), List.of(version), removeGroup), ApiRequests.idempotencyKey(idempotencyKey));
        return new ApiViews.DeleteResult(id, item.foodName(), result.historyCount(), result.masterRemoved());
    }

    private void requireMasterVersion(long masterId, Long masterVersion) {
        var master = masters.find(masterId);
        if (masterVersion == null || master.versionNo() != masterVersion)
            throw new ApiException(HttpStatus.CONFLICT, "STALE_MASTER",
                    "선택한 음식이 변경되었어. 최신 정보를 다시 확인해줘.");
    }

    private static OffsetDateTime expectedUpdatedAt(String raw) {
        if (raw == null || raw.isBlank())
            throw new ApiException(HttpStatus.BAD_REQUEST, "EXPECTED_UPDATED_AT_REQUIRED",
                    "expectedUpdatedAt이 필요해. 상세 응답의 item.updatedAt을 보내줘.");
        try {
            return OffsetDateTime.parse(raw.strip());
        } catch (DateTimeParseException invalid) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EXPECTED_UPDATED_AT",
                    "expectedUpdatedAt은 ISO-8601 시각이어야 해. 예: 2026-12-10T10:33:44+09:00");
        }
    }

    /** 화면의 폼 검증(FoodFormValidation)을 같은 입력으로 돌려 필드별 메시지를 모은다. */
    private void validate(FoodCreateForm form, Map<String, String> errors) {
        var binding = new BeanPropertyBindingResult(form, "foodForm");
        formValidation.collect(form, binding);
        binding.getFieldErrors().forEach(error -> errors.putIfAbsent(error.getField(),
                error.getDefaultMessage() == null ? "값을 확인해줘." : error.getDefaultMessage()));
        binding.getGlobalErrors().forEach(error -> errors.putIfAbsent("",
                error.getDefaultMessage() == null ? "입력 내용을 확인해줘." : error.getDefaultMessage()));
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
