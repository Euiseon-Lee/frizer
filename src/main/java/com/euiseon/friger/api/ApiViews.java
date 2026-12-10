package com.euiseon.friger.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * /api/v1의 JSON 모양. 저장 값(enum 코드)은 그대로 두고 한국어 표시 이름을 옆에 붙인다.
 * 날짜는 ISO(yyyy-MM-dd), 시각은 Asia/Seoul 오프셋을 가진 ISO-8601이다.
 */
public final class ApiViews {
    private ApiViews() {}

    public record Category(String majorCode, String majorLabel, String minorCode, String minorLabel, String label) {}

    public record Master(long id, String foodName, String category, long version, Category categoryLabel) {}

    public record Item(
            long id,
            long masterId,
            String foodName,
            String storage,
            String storageLabel,
            String category,
            Category categoryLabel,
            BigDecimal quantityAmount,
            String quantityUnit,
            String quantityText,
            LocalDate expiredAt,
            LocalDate sellByAt,
            LocalDate purchasedAt,
            LocalDate openedAt,
            LocalDate frozenAt,
            String openingStatus,
            String openingLabel,
            LocalDate openingConfirmedAt,
            String sourceType,
            String sourceLabel,
            String freezeType,
            String freezeLabel,
            String status,
            boolean needsReview,
            boolean warningPaused,
            boolean warningPausedForever,
            LocalDate warningPausedUntil,
            String memo,
            String capacityText,
            String sourceMemo,
            String registrationQuantity,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {}

    public record Filters(String storage, boolean warning, boolean ended) {}

    /** items·masters는 필터를 적용한 결과, totalItems·warningItems는 같은 화면 범위 전체다. */
    public record Summary(int items, int masters, int totalItems, int warningItems,
                          Map<String, Integer> byStorage) {}

    public record ItemList(LocalDate asOf, Filters filters, Summary summary, List<Item> items) {}

    /** version은 수량 처리 요청의 낙관적 잠금 값이다. lastHistoryId·cancellable은 취소에 쓴다. */
    public record QuantityState(long version, boolean cancellable, Long lastHistoryId, String lastAction) {}

    public record ItemDetail(Item item, Master master, QuantityState quantity) {}

    public record PatchResult(boolean changed, ItemDetail item) {}

    public record QuantityResult(long historyId, String action, String quantityText, Long separatedItemId,
                                 ItemDetail item) {}

    public record DeleteResult(long itemId, String foodName, int historyCount, boolean masterRemoved) {}

    public record Minor(String code, String label, String example) {}

    public record Major(String code, String label, String example, boolean requiresMinor, List<Minor> minors) {}

    public record Catalog(List<Major> majors) {}

    /** 요리 등록에서 고를 수 있는 재료(수량·단위가 있는 보관 항목). version은 요리 저장의 낙관적 잠금 값이다. */
    public record CookingChoice(long foodId, long masterId, String foodName, String category, Category categoryLabel,
                                String storage, String storageLabel, BigDecimal quantityAmount, String quantityUnit,
                                String quantityText, long version) {}

    public record CookingRecord(java.util.UUID id, Long resultFoodId, String foodName, BigDecimal quantityAmount,
                                BigDecimal originalQuantityAmount, String quantityUnit, String quantityText,
                                LocalDate cookedAt, long version, boolean resultExists, OffsetDateTime createdAt) {}

    public record CookingIngredient(long foodId, String foodName, String quantityUnit, BigDecimal usedAmount,
                                    String usedText, BigDecimal beforeAmount, BigDecimal afterAmount,
                                    String beforeText, String afterText, long historyId, boolean itemExists) {}

    public record CookingDetail(CookingRecord cooking, List<CookingIngredient> ingredients) {}

    public record CookingPreviewIngredient(long foodId, String foodName, long version, BigDecimal usedAmount,
                                           String usedText, BigDecimal remainingAmount, String remainingText) {}

    /** 저장 전 확인 화면과 같은 계산 결과. remainingText는 등록 후 잔량이다. */
    public record CookingPreview(String foodName, BigDecimal quantityAmount, String quantityUnit, String quantityText,
                                 BigDecimal consumedAmount, String remainingText,
                                 List<CookingPreviewIngredient> ingredients) {}
}
