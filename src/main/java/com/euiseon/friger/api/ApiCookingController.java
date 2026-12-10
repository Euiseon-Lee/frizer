package com.euiseon.friger.api;

import com.euiseon.friger.cooking.CookingDao;
import com.euiseon.friger.cooking.CookingService;
import com.euiseon.friger.inventory.exception.InvalidFoodException;
import com.euiseon.friger.inventory.service.FoodMasterService;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 요리 등록을 JSON으로 노출한다. 저장은 화면과 같은 CookingService.create를 그대로 호출하므로
 * 재료 차감, 결과 음식 등록, 소비 기록, 영수증(중복 요청) 처리가 화면과 동일하다.
 *
 * <p>화면의 확인 단계(preview)도 API로 제공한다: 저장 전에 재료별 잔량과 오류를 먼저 볼 수 있다.
 * 요리 수량 정정(correct)은 이번 범위에 넣지 않았다.
 */
@RestController
@RequestMapping("/api/v1")
public class ApiCookingController {
    private static final String API_ROOT = "/api/v1";

    private final CookingService cooking;
    private final CookingDao cookingDao;
    private final FoodMasterService masters;
    private final ApiViewFactory views;

    public ApiCookingController(CookingService cooking, CookingDao cookingDao, FoodMasterService masters,
                                ApiViewFactory views) {
        this.cooking = cooking;
        this.cookingDao = cookingDao;
        this.masters = masters;
        this.views = views;
    }

    /** 요리에 쓸 수 있는 재료: 수량과 단위가 있는 보관 항목. */
    @GetMapping("/cooking/choices")
    public List<ApiViews.CookingChoice> choices() {
        return views.cookingChoices();
    }

    /** 저장 전 확인. 재고를 바꾸지 않는다. */
    @PostMapping("/cooking/preview")
    public ApiViews.CookingPreview preview(@RequestBody ApiRequests.CookingRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        Map<String, String> errors = new LinkedHashMap<>();
        var form = request.toForm(ApiRequests.idempotencyKey(idempotencyKey), errors);
        if (!errors.isEmpty()) throw new InvalidFoodException(errors);
        return views.cookingPreview(form);
    }

    /** 요리 등록과 재료 차감. 같은 Idempotency-Key로 다시 보내면 이전 기록을 그대로 돌려준다. */
    @PostMapping("/cooking")
    public ResponseEntity<ApiViews.CookingDetail> create(@RequestBody ApiRequests.CookingRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        Map<String, String> errors = new LinkedHashMap<>();
        UUID requestId = ApiRequests.idempotencyKey(idempotencyKey);
        var form = request.toForm(requestId, errors);
        if (!errors.isEmpty()) throw new InvalidFoodException(errors);
        if (request.masterId() != null) requireMasterVersion(request.masterId(), request.masterVersion());
        boolean replayed = cookingDao.find(requestId) != null;
        UUID cookingId = cooking.create(form);
        var detail = views.cookingDetail(cookingId);
        return replayed ? ResponseEntity.ok(detail)
                : ResponseEntity.created(URI.create(API_ROOT + "/cooking/" + cookingId)).body(detail);
    }

    @GetMapping("/cooking/{id}")
    public ApiViews.CookingDetail detail(@PathVariable UUID id) {
        return views.cookingDetail(id);
    }

    private void requireMasterVersion(long masterId, Long masterVersion) {
        var master = masters.find(masterId);
        if (masterVersion == null || master.versionNo() != masterVersion)
            throw new ApiException(HttpStatus.CONFLICT, "STALE_MASTER",
                    "선택한 음식이 변경되었어. 최신 정보를 다시 확인해줘.");
    }
}
