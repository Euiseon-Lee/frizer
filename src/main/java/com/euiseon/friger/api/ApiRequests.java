package com.euiseon.friger.api;

import com.euiseon.friger.common.type.FoodSourceType;
import com.euiseon.friger.common.type.FreezeType;
import com.euiseon.friger.common.type.OpeningStatus;
import com.euiseon.friger.common.type.StorageType;
import com.euiseon.friger.cooking.CookingForm;
import com.euiseon.friger.inventory.dto.FoodCreateForm;
import com.euiseon.friger.inventory.service.FoodQuantityService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * /api/v1의 JSON 요청 본문.
 *
 * <p>날짜와 enum 코드를 문자열로 받는 이유는 잘못된 값이 어느 필드인지 알려주기 위해서다.
 * 본문을 그대로 {@link FoodCreateForm}으로 바꾸고, 검증은 화면과 같은
 * {@code FoodFormValidation}에 맡긴다.
 */
public final class ApiRequests {
    private ApiRequests() {}

    /** 새 음식 등록과 기존 음식에 추가 구매. masterId를 주면 masterVersion도 필요하다. */
    public record RegisterRequest(
            String foodName,
            String storageType,
            String category,
            BigDecimal quantityAmount,
            String quantityUnit,
            String expiredAt,
            String sellByAt,
            String purchasedAt,
            String openedAt,
            String frozenAt,
            Boolean freezeToday,
            String freezeType,
            String sourceType,
            String openingStatus,
            String memo,
            String capacityText,
            String sourceMemo,
            Boolean warningPaused,
            String warningPausedUntil,
            Boolean warningForever,
            String categoryMajorCode,
            String categoryMinorCode,
            Long masterId,
            Long masterVersion) {

        FoodCreateForm toForm(Map<String, String> errors) {
            return new FoodCreateForm(
                    foodName,
                    value(StorageType.class, storageType, "storageType", errors),
                    category,
                    quantityAmount,
                    date(expiredAt, "expiredAt", errors),
                    date(purchasedAt, "purchasedAt", errors),
                    date(openedAt, "openedAt", errors),
                    date(frozenAt, "frozenAt", errors),
                    value(FoodSourceType.class, sourceType, "sourceType", errors),
                    value(FreezeType.class, freezeType, "freezeType", errors),
                    Boolean.TRUE.equals(freezeToday),
                    memo,
                    capacityText,
                    sourceMemo,
                    date(sellByAt, "sellByAt", errors),
                    quantityUnit,
                    Boolean.TRUE.equals(warningPaused),
                    date(warningPausedUntil, "warningPausedUntil", errors),
                    Boolean.TRUE.equals(warningForever),
                    value(OpeningStatus.class, openingStatus, "openingStatus", errors));
        }
    }

    /**
     * 부분 수정. 보내지 않은 필드(null)는 지금 값을 그대로 두고, 빈 문자열은 그 값을 비운다.
     * 분류는 코드로만 바꾼다(화면의 자유 입력 분류는 저장된 표시 문자열이다).
     */
    public record PatchRequest(
            String foodName,
            String storageType,
            BigDecimal quantityAmount,
            String quantityUnit,
            String expiredAt,
            String sellByAt,
            String purchasedAt,
            String openedAt,
            String frozenAt,
            Boolean freezeToday,
            String freezeType,
            String sourceType,
            String openingStatus,
            String memo,
            String capacityText,
            String sourceMemo,
            Boolean warningPaused,
            String warningPausedUntil,
            Boolean warningForever,
            String categoryMajorCode,
            String categoryMinorCode,
            String expectedUpdatedAt,
            String editMode,
            Boolean merge,
            Long mergeTargetId,
            Long mergeTargetVersion) {

        FoodCreateForm applyTo(FoodCreateForm base, Map<String, String> errors) {
            return new FoodCreateForm(
                    foodName == null ? base.foodName() : foodName,
                    storageType == null ? base.storageType()
                            : value(StorageType.class, storageType, "storageType", errors),
                    base.category(),
                    quantityAmount == null ? base.quantityAmount() : quantityAmount,
                    date(expiredAt, "expiredAt", base.expiredAt(), errors),
                    date(purchasedAt, "purchasedAt", base.purchasedAt(), errors),
                    date(openedAt, "openedAt", base.openedAt(), errors),
                    date(frozenAt, "frozenAt", base.frozenAt(), errors),
                    sourceType == null ? base.sourceType()
                            : value(FoodSourceType.class, sourceType, "sourceType", errors),
                    freezeType == null ? base.freezeType()
                            : value(FreezeType.class, freezeType, "freezeType", errors),
                    freezeToday == null ? Boolean.TRUE.equals(base.freezeToday()) : freezeToday,
                    memo == null ? base.memo() : memo,
                    capacityText == null ? base.capacityText() : capacityText,
                    sourceMemo == null ? base.sourceMemo() : sourceMemo,
                    date(sellByAt, "sellByAt", base.sellByAt(), errors),
                    quantityUnit == null ? base.quantityUnit() : quantityUnit,
                    warningPaused == null ? Boolean.TRUE.equals(base.warningPaused()) : warningPaused,
                    date(warningPausedUntil, "warningPausedUntil", base.warningPausedUntil(), errors),
                    warningForever == null ? Boolean.TRUE.equals(base.warningForever()) : warningForever,
                    openingStatus == null ? base.openingStatus()
                            : value(OpeningStatus.class, openingStatus, "openingStatus", errors));
        }
    }

    /** 소비·폐기·취소. version은 상세 응답의 quantity.version이다. */
    public record QuantityRequest(
            String action,
            BigDecimal quantity,
            Long version,
            Long historyId,
            String remainingOpening,
            String openedAt,
            BigDecimal openedQuantity,
            String openingMode) {

        FoodQuantityService.Action parseAction(Map<String, String> errors) {
            var parsed = value(FoodQuantityService.Action.class, action, "action", errors);
            if (parsed == null && !errors.containsKey("action"))
                errors.put("action", "action은 CONSUME, DISCARD, CANCEL 중 하나여야 해.");
            return parsed;
        }

        OpeningStatus remainingOpening(Map<String, String> errors) {
            return value(OpeningStatus.class, remainingOpening, "remainingOpening", errors);
        }

        LocalDate openedAt(Map<String, String> errors) {
            return date(openedAt, "openedAt", errors);
        }
    }

    /** Idempotency-Key는 선택이다. 없으면 요청마다 새 UUID를 만들어 영수증 중복을 막는다. */    static UUID idempotencyKey(String header) {
        if (header == null || header.isBlank()) return UUID.randomUUID();
        try {
            return UUID.fromString(header.strip());
        } catch (IllegalArgumentException invalid) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key는 UUID 형식이어야 해.");
        }
    }

    /**
     * 요리 등록. 재료의 version은 GET /api/v1/cooking/choices가 준 값이다.
     * masterId를 주면 만들어진 요리를 그 음식 그룹의 새 구매 항목으로 등록한다.
     */
    public record CookingRequest(
            String foodName,
            String storageType,
            BigDecimal quantityAmount,
            String quantityUnit,
            String cookedAt,
            String frozenAt,
            String memo,
            String capacityText,
            BigDecimal consumedAmount,
            String categoryMajorCode,
            String categoryMinorCode,
            Long masterId,
            Long masterVersion,
            List<CookingIngredientRequest> ingredients) {

        CookingForm toForm(UUID requestId, Map<String, String> errors) {
            List<CookingIngredientRequest> requested = ingredients == null ? List.of() : ingredients;
            List<CookingForm.IngredientInput> rows = new ArrayList<>();
            for (int index = 0; index < requested.size(); index++) {
                var row = requested.get(index);
                if (row == null || row.foodId() == null) {
                    errors.put("ingredients[" + index + "].foodId", "재료 항목 ID가 필요해.");
                    continue;
                }
                if (row.amount() == null) {
                    errors.put("ingredients[" + index + "].amount", "사용량이 필요해.");
                    continue;
                }
                rows.add(new CookingForm.IngredientInput(row.foodId(), row.version(), row.amount(), true));
            }
            return new CookingForm(requestId, foodName, masterId, masterVersion,
                    clean(categoryMajorCode), clean(categoryMinorCode), quantityAmount, quantityUnit,
                    date(cookedAt, "cookedAt", errors), value(StorageType.class, storageType, "storageType", errors),
                    date(frozenAt, "frozenAt", errors), memo, capacityText, consumedAmount, rows);
        }
    }

    public record CookingIngredientRequest(Long foodId, Long version, BigDecimal amount) {}

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static <E extends Enum<E>> E value(Class<E> type, String raw, String field, Map<String, String> errors) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Enum.valueOf(type, raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            errors.put(field, "값은 " + String.join(", ", Arrays.stream(type.getEnumConstants()).map(Enum::name).toList())
                    + " 중 하나여야 해.");
            return null;
        }
    }

    /** 빈 문자열은 "값 없음"이다. 날짜 형식이 틀리면 그 필드에 오류를 남긴다. */
    private static LocalDate date(String raw, String field, Map<String, String> errors) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDate.parse(raw.strip());
        } catch (DateTimeParseException invalid) {
            errors.put(field, "날짜는 yyyy-MM-dd 형식이어야 해.");
            return null;
        }
    }

    /** 부분 수정용: null은 지금 값을 유지하고, 빈 문자열은 값을 비운다. */
    private static LocalDate date(String raw, String field, LocalDate keep, Map<String, String> errors) {
        return raw == null ? keep : date(raw, field, errors);
    }
}
