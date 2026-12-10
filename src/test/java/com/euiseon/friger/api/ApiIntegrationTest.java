package com.euiseon.friger.api;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.euiseon.friger.account.AccountService;
import com.euiseon.friger.common.type.FoodSourceType;
import com.euiseon.friger.common.type.StorageType;
import com.euiseon.friger.inventory.dto.FoodCreateForm;
import com.euiseon.friger.inventory.service.InventoryService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * /api/v1의 인증·등록·수정·수량·삭제·요리 흐름과 화면 인증(CSRF·세션)이 그대로인지 확인한다.
 * 화면 보안은 SecurityIntegrationTest가, 요리 규칙은 CookingIntegrationTest가 따로 검증한다.
 */
@SpringBootTest(properties = {
        "frizer.security.enabled=true",
        "FRIZER_LOGIN_USERNAME=owner",
        "FRIZER_LOGIN_PASSWORD=test-only-strong-password",
        "frizer.api.token=test-only-api-token-0123456789",
        "frizer.api.user=owner"})
@AutoConfigureMockMvc
@Testcontainers
class ApiIntegrationTest {
    private static final String TOKEN = "test-only-api-token-0123456789";

    @Container static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:18.6");
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DB::getJdbcUrl);
        registry.add("spring.datasource.username", DB::getUsername);
        registry.add("spring.datasource.password", DB::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired AccountService accounts;
    @Autowired InventoryService inventory;

    @BeforeEach void clean() {
        SecurityContextHolder.clearContext();
        // 취소 이력은 자기 자신을 참조하고, 이력은 요리 기록을 참조한다(FK). 삭제 순서를 지킨다.
        jdbc.update("DELETE FROM food_history WHERE reversal_of_history_id IS NOT NULL");
        for (String table : List.of("food_delete_receipt", "food_quantity_receipt", "food_registration_receipt",
                "food_item_move_receipt", "food_merge_receipt", "food_split_receipt", "food_history",
                "cooking_correction_receipt", "cooking_ingredient", "cooking_record", "food_item", "food_master"))
            jdbc.update("DELETE FROM " + table);
        jdbc.update("DELETE FROM app_user WHERE user_id<>1");
        jdbc.update("UPDATE app_user SET login_id='owner',enabled=true,role='USER' WHERE user_id=1");
    }

    @AfterEach void clearUser() { SecurityContextHolder.clearContext(); }

    private MockHttpServletRequestBuilder api(MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON);
    }

    private MvcResult register(String body) throws Exception {
        return mvc.perform(api(post("/api/v1/inventory")).content(body))
                .andExpect(status().isCreated()).andReturn();
    }

    private long registerAndRead(String body) throws Exception {
        return json.readTree(register(body).getResponse().getContentAsString()).path("item").path("id").asLong();
    }

    private static String food(String name, String storage, String amount, String unit, String expiredAt) {
        return """
                {"foodName":"%s","storageType":"%s","quantityAmount":%s,"quantityUnit":"%s","expiredAt":%s,
                 "categoryMajorCode":"kimchi"}
                """.formatted(name, storage, amount, unit, expiredAt == null ? "null" : "\"" + expiredAt + "\"");
    }

    private JsonNode detail(long id) throws Exception {
        return json.readTree(mvc.perform(api(get("/api/v1/inventory/" + id)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test void rejectedWithoutBearerTokenAndNeverRedirectsToLogin() throws Exception {
        mvc.perform(get("/api/v1/inventory"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"frizer\""))
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
        mvc.perform(get("/api/v1/inventory").header(HttpHeaders.AUTHORIZATION, "Bearer wrong-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        mvc.perform(post("/api/v1/inventory").contentType(MediaType.APPLICATION_JSON).content(food("우유", "FRIDGE", "1", "개", null)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
        mvc.perform(get("/api/v1/inventory").header(HttpHeaders.AUTHORIZATION, "Basic " + TOKEN))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
    }

    @Test void browserSessionCannotStandInForTheApiToken() throws Exception {
        var login = mvc.perform(post("/login").with(csrf())
                        .param("username", "owner").param("password", "test-only-strong-password"))
                .andExpect(status().is3xxRedirection()).andReturn();
        var session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/inventory").session(session)).andExpect(status().isOk());
        // 세션은 있어도 /api/**는 토큰 없이는 열리지 않는다(CSRF 우회 방지).
        mvc.perform(get("/api/v1/inventory").session(session))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
    }

    @Test void webFormsKeepTheirCsrfRequirement() throws Exception {
        mvc.perform(post("/inventory").with(user(accounts.loadUserByUsername("owner"))))
                .andExpect(status().isForbidden());
        mvc.perform(api(post("/api/v1/inventory")).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .content(food("우유", "FRIDGE", "1", "개", null)))
                .andExpect(status().isCreated());
    }

    @Test void categoryCatalogComesFromTheSharedCatalog() throws Exception {
        mvc.perform(api(get("/api/v1/categories")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.majors[*].code", hasItem("kimchi")))
                .andExpect(jsonPath("$.majors[*].code", hasItem("meat")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("meat_beef")));
    }

    @Test void listsActiveItemsWithSummaryAndFilters() throws Exception {
        long milk = registerAndRead(food("우유", "FRIDGE", "2", "개", LocalDate.now().plusDays(3).toString()));
        long oldBeef = registerAndRead(food("소고기", "FREEZER", "500", "g", LocalDate.now().minusDays(1).toString()));
        long kimchi = registerAndRead(food("김치", "ROOM", "1", "통", null));

        mvc.perform(api(get("/api/v1/inventory")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.asOf").value(LocalDate.now().toString()))
                .andExpect(jsonPath("$.summary.items").value(3))
                .andExpect(jsonPath("$.summary.masters").value(3))
                .andExpect(jsonPath("$.summary.totalItems").value(3))
                .andExpect(jsonPath("$.summary.warningItems").value(1))
                .andExpect(jsonPath("$.summary.byStorage.ROOM").value(1))
                .andExpect(jsonPath("$.summary.byStorage.FREEZER").value(1))
                .andExpect(jsonPath("$.items[0].categoryLabel.majorCode").value("kimchi"))
                .andExpect(jsonPath("$.items[0].storageLabel").isNotEmpty());

        mvc.perform(api(get("/api/v1/inventory").param("storage", "FREEZER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.items").value(1))
                .andExpect(jsonPath("$.filters.storage").value("FREEZER"))
                .andExpect(jsonPath("$.items[0].id").value((int) oldBeef));

        mvc.perform(api(get("/api/v1/inventory").param("warning", "true")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.items").value(1))
                .andExpect(jsonPath("$.items[0].id").value((int) oldBeef))
                .andExpect(jsonPath("$.items[0].needsReview").value(true));

        mvc.perform(api(get("/api/v1/inventory").param("ended", "true")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.items").value(0));

        mvc.perform(api(get("/api/v1/inventory").param("storage", "BASEMENT")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        mvc.perform(api(get("/api/v1/inventory/" + milk))).andExpect(jsonPath("$.item.id").value((int) milk));
        mvc.perform(api(get("/api/v1/inventory/" + kimchi))).andExpect(jsonPath("$.item.quantityText").value("1통"));
    }

    @Test void registrationReportsFieldErrorsWithStructuredBodies() throws Exception {
        mvc.perform(api(post("/api/v1/inventory")).content(food("", "FRIDGE", "1", "개", null)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields.foodName").isNotEmpty());
        mvc.perform(api(post("/api/v1/inventory")).content("""
                        {"foodName":"우유","storageType":"FRIDGE","quantityAmount":0,"quantityUnit":"개","categoryMajorCode":"kimchi"}
                        """))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.quantityAmount").isNotEmpty());
        mvc.perform(api(post("/api/v1/inventory")).content("""
                        {"foodName":"우유","storageType":"BASEMENT","quantityAmount":1,"quantityUnit":"개","categoryMajorCode":"kimchi"}
                        """))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.storageType").isNotEmpty());
        mvc.perform(api(post("/api/v1/inventory")).content("""
                        {"foodName":"우유","storageType":"FRIDGE","quantityAmount":1,"quantityUnit":"개"}
                        """))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.categoryMajorCode").isNotEmpty());
        mvc.perform(api(post("/api/v1/inventory")).content("""
                        {"foodName":"우유","storageType":"FRIDGE","quantityAmount":1,"quantityUnit":"개","categoryMajorCode":"nope"}
                        """))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.categoryMajorCode").isNotEmpty());
        mvc.perform(api(post("/api/v1/inventory")).content("{not json")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_JSON"));
        mvc.perform(api(post("/api/v1/inventory")).content(food("우유", "FRIDGE", "1", "개", null)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, org.hamcrest.Matchers.startsWith("/api/v1/inventory/")))
                .andExpect(jsonPath("$.item.quantityText").value("1개"))
                .andExpect(jsonPath("$.quantity.version").value(0));
    }

    @Test void repeatedIdempotencyKeyReturnsTheOriginalItem() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = food("우유", "FRIDGE", "1", "개", null);
        long id = json.readTree(mvc.perform(api(post("/api/v1/inventory")).header("Idempotency-Key", key).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("item").path("id").asLong();
        mvc.perform(api(post("/api/v1/inventory")).header("Idempotency-Key", key).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.item.id").value((int) id));
        mvc.perform(api(get("/api/v1/inventory"))).andExpect(jsonPath("$.summary.items").value(1));
        mvc.perform(api(post("/api/v1/inventory")).header("Idempotency-Key", key)
                        .content(food("우유", "FRIDGE", "2", "개", null)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").isNotEmpty());
        mvc.perform(api(post("/api/v1/inventory")).header("Idempotency-Key", "not-a-uuid").content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));
    }

    @Test void anotherAccountCannotReadTheItem() throws Exception {
        long foreign = foreignItem();
        mvc.perform(api(get("/api/v1/inventory/" + foreign)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(api(get("/api/v1/inventory"))).andExpect(jsonPath("$.summary.items").value(0));
        mvc.perform(api(get("/api/v1/inventory/999999")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    private long foreignItem() {
        var principal = accounts.loadUserByUsername(secondAccount());
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        try {
            return inventory.createCategorized(new FoodCreateForm("남의 우유", StorageType.FRIDGE, null,
                    BigDecimal.ONE, null, null, null, null, FoodSourceType.PURCHASE, null, false,
                    null, null, null, null, "개"), null, null, "kimchi", null);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private String secondAccount() {
        jdbc.update("INSERT INTO app_user(login_id,password_hash,role,enabled) VALUES('tester',?,'USER',true)",
                PasswordEncoderFactories.createDelegatingPasswordEncoder().encode("test-only-second-password"));
        return "tester";
    }

    @Test void patchChangesOnlyProvidedFieldsAndRejectsStaleVersions() throws Exception {
        long id = registerAndRead(food("우유", "FRIDGE", "2", "개", LocalDate.now().plusDays(2).toString()));
        var detail = detail(id);
        String updatedAt = detail.path("item").path("updatedAt").asText();

        mvc.perform(api(patch("/api/v1/inventory/" + id)).content("""
                        {"memo":"바꾼 메모","expectedUpdatedAt":"%s"}
                        """.formatted(updatedAt)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.item.item.memo").value("바꾼 메모"))
                .andExpect(jsonPath("$.item.item.quantityText").value("2개"))
                .andExpect(jsonPath("$.item.item.expiredAt").value(LocalDate.now().plusDays(2).toString()));

        mvc.perform(api(patch("/api/v1/inventory/" + id)).content("""
                        {"memo":"다시","expectedUpdatedAt":"%s"}
                        """.formatted(updatedAt)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_ITEM"));
        mvc.perform(api(patch("/api/v1/inventory/" + id)).content("{\"memo\":\"x\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXPECTED_UPDATED_AT_REQUIRED"));
        mvc.perform(api(patch("/api/v1/inventory/999999")).content("""
                        {"memo":"x","expectedUpdatedAt":"2026-01-01T00:00:00+09:00"}
                        """))
                .andExpect(status().isNotFound());
    }

    @Test void quantityConsumeCancelAndStaleVersion() throws Exception {
        long id = registerAndRead(food("우유", "FRIDGE", "2", "개", null));
        long version = detail(id).path("quantity").path("version").asLong();

        // 남은 수량의 개봉 상태는 화면과 같이 요구된다.
        mvc.perform(api(post("/api/v1/inventory/" + id + "/quantity")).content("""
                        {"action":"CONSUME","version":%d,"quantity":1}
                        """.formatted(version)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.remainingOpening").isNotEmpty());

        var consumed = json.readTree(mvc.perform(api(post("/api/v1/inventory/" + id + "/quantity")).content("""
                        {"action":"CONSUME","version":%d,"quantity":1,"remainingOpening":"UNOPENED"}
                        """.formatted(version)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityText").value("1개"))
                .andExpect(jsonPath("$.item.item.quantityText").value("1개"))
                .andReturn().getResponse().getContentAsString());

        mvc.perform(api(post("/api/v1/inventory/" + id + "/quantity")).content("""
                        {"action":"CONSUME","version":%d,"quantity":1}
                        """.formatted(version)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_ITEM"));

        long historyId = consumed.path("historyId").asLong();
        long nextVersion = consumed.path("item").path("quantity").path("version").asLong();
        mvc.perform(api(post("/api/v1/inventory/" + id + "/quantity")).content("""
                        {"action":"CANCEL","version":%d,"historyId":%d}
                        """.formatted(nextVersion, historyId + 1)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_CANCELLABLE"));
        mvc.perform(api(post("/api/v1/inventory/" + id + "/quantity")).content("""
                        {"action":"CANCEL","version":%d,"historyId":%d}
                        """.formatted(nextVersion, historyId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.quantityText").value("2개"))
                .andExpect(jsonPath("$.item.item.quantityText").value("2개"));
    }

    @Test void deleteRemovesTheItemAndItsGroup() throws Exception {
        long id = registerAndRead(food("우유", "FRIDGE", "1", "개", null));
        mvc.perform(api(delete("/api/v1/inventory/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemId").value((int) id))
                .andExpect(jsonPath("$.masterRemoved").value(true));
        mvc.perform(api(get("/api/v1/inventory/" + id))).andExpect(status().isNotFound());
        mvc.perform(api(delete("/api/v1/inventory/" + id))).andExpect(status().isNotFound());
        assertThatCount("SELECT count(*) FROM food_master", 0);
    }

    @Test void cookingChoicesPreviewAndRegistrationDeductIngredients() throws Exception {
        long potato = registerAndRead(food("감자", "FRIDGE", "3", "개", null));
        var choices = json.readTree(mvc.perform(api(get("/api/v1/cooking/choices")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].foodId").value((int) potato))
                .andExpect(jsonPath("$[0].quantityText").value("3개"))
                .andReturn().getResponse().getContentAsString());
        long version = choices.get(0).path("version").asLong();

        String body = """
                {"foodName":"카레","quantityAmount":4,"quantityUnit":"인분","storageType":"FRIDGE",
                 "cookedAt":"%s","categoryMajorCode":"dish","categoryMinorCode":"dish_soup","consumedAmount":1,
                 "ingredients":[{"foodId":%d,"version":%d,"amount":1}]}
                """.formatted(LocalDate.now().toString(), potato, version);

        mvc.perform(api(post("/api/v1/cooking/preview")).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.foodName").value("카레"))
                .andExpect(jsonPath("$.quantityText").value("4인분"))
                .andExpect(jsonPath("$.remainingText").value("3인분"))
                .andExpect(jsonPath("$.ingredients[0].usedText").value("1개"))
                .andExpect(jsonPath("$.ingredients[0].remainingText").value("2개"));
        mvc.perform(api(get("/api/v1/inventory/" + potato))).andExpect(jsonPath("$.item.quantityText").value("3개"));

        String key = UUID.randomUUID().toString();
        var created = json.readTree(mvc.perform(api(post("/api/v1/cooking")).header("Idempotency-Key", key).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, org.hamcrest.Matchers.startsWith("/api/v1/cooking/")))
                .andExpect(jsonPath("$.cooking.foodName").value("카레"))
                .andExpect(jsonPath("$.cooking.quantityText").value("4인분"))
                .andExpect(jsonPath("$.ingredients[0].usedText").value("1개"))
                .andReturn().getResponse().getContentAsString());
        String cookingId = created.path("cooking").path("id").asText();
        long resultFoodId = created.path("cooking").path("resultFoodId").asLong();

        mvc.perform(api(get("/api/v1/inventory/" + potato))).andExpect(jsonPath("$.item.quantityText").value("2개"));
        mvc.perform(api(get("/api/v1/inventory/" + resultFoodId)))
                .andExpect(jsonPath("$.item.quantityText").value("3인분"))
                .andExpect(jsonPath("$.item.sourceType").value("COOKED"));

        // 같은 키로 다시 보내면 이전 기록을 돌려주고 재료를 두 번 차감하지 않는다.
        mvc.perform(api(post("/api/v1/cooking")).header("Idempotency-Key", key).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cooking.id").value(cookingId));
        mvc.perform(api(get("/api/v1/inventory/" + potato))).andExpect(jsonPath("$.item.quantityText").value("2개"));

        mvc.perform(api(get("/api/v1/cooking/" + cookingId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cooking.cookedAt").value(LocalDate.now().toString()))
                .andExpect(jsonPath("$.ingredients[0].foodId").value((int) potato));
        mvc.perform(api(get("/api/v1/cooking/" + UUID.randomUUID())))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test void cookingValidatesIngredientsAndCategoryBeforeChangingStock() throws Exception {
        long potato = registerAndRead(food("감자", "FRIDGE", "3", "개", null));
        long version = json.readTree(mvc.perform(api(get("/api/v1/cooking/choices")))
                .andReturn().getResponse().getContentAsString()).get(0).path("version").asLong();
        mvc.perform(api(post("/api/v1/cooking")).content("""
                        {"foodName":"카레","quantityAmount":4,"quantityUnit":"인분","storageType":"FRIDGE",
                         "cookedAt":"%s","ingredients":[{"foodId":%d,"version":%d,"amount":2}]}
                        """.formatted(LocalDate.now().toString(), potato, version)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.categoryMajorCode").isNotEmpty());
        mvc.perform(api(post("/api/v1/cooking")).content("""
                        {"foodName":"카레","quantityAmount":4,"quantityUnit":"인분","storageType":"FRIDGE",
                         "cookedAt":"%s","categoryMajorCode":"dish","categoryMinorCode":"dish_soup",
                         "ingredients":[{"foodId":%d,"version":%d,"amount":9}]}
                        """.formatted(LocalDate.now().toString(), potato, version)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").isNotEmpty());
        mvc.perform(api(post("/api/v1/cooking")).content("""
                        {"foodName":"카레","quantityAmount":4,"quantityUnit":"인분","storageType":"FRIDGE",
                         "cookedAt":"%s","categoryMajorCode":"dish","categoryMinorCode":"dish_soup","ingredients":[]}
                        """.formatted(LocalDate.now().toString())))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").isNotEmpty());
        mvc.perform(api(get("/api/v1/inventory/" + potato))).andExpect(jsonPath("$.item.quantityText").value("3개"));
        assertThatCount("SELECT count(*) FROM cooking_record", 0);
    }

    @Test void historyListsEveryChangeForTheItemNewestFirst() throws Exception {
        long id = registerAndRead(food("우유", "FRIDGE", "2", "개", null));
        long version = detail(id).path("quantity").path("version").asLong();
        var consumed = json.readTree(mvc.perform(api(post("/api/v1/inventory/" + id + "/quantity")).content("""
                        {"action":"CONSUME","version":%d,"quantity":1,"remainingOpening":"UNOPENED"}
                        """.formatted(version)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long historyId = consumed.path("historyId").asLong();

        // 등록과 소비가 최신 순으로 오고, 수량을 바꾼 기록에는 변화량·잔량이 붙는다.
        mvc.perform(api(get("/api/v1/inventory/" + id + "/history")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemId").value((int) id))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.quantity.lastHistoryId").value((int) historyId))
                .andExpect(jsonPath("$.quantity.cancellable").value(true))
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.events[0].historyId").value((int) historyId))
                .andExpect(jsonPath("$.events[0].action").value("CONSUME"))
                .andExpect(jsonPath("$.events[0].actionLabel").value("소비"))
                .andExpect(jsonPath("$.events[0].changeText").value("-1개"))
                .andExpect(jsonPath("$.events[0].remainingText").value("1개"))
                .andExpect(jsonPath("$.events[0].foodName").value("우유"))
                .andExpect(jsonPath("$.events[0].cancellable").value(true))
                .andExpect(jsonPath("$.events[0].changes[0].label").value("수량"))
                .andExpect(jsonPath("$.events[0].merge").doesNotExist())
                .andExpect(jsonPath("$.events[1].action").value("CREATE"))
                .andExpect(jsonPath("$.events[1].actionLabel").value("등록"))
                .andExpect(jsonPath("$.events[1].quantityText").value("2개"));

        String updatedAt = detail(id).path("item").path("updatedAt").asText();
        mvc.perform(api(patch("/api/v1/inventory/" + id)).content("""
                        {"storageType":"ROOM","expectedUpdatedAt":"%s"}
                        """.formatted(updatedAt)))
                .andExpect(status().isOk());

        // 보관 위치만 바꾼 수정도 이력에 남고, 그 뒤에는 마지막 수량 처리를 되돌릴 수 없다(화면과 같은 규칙).
        mvc.perform(api(get("/api/v1/inventory/" + id + "/history")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(3))
                .andExpect(jsonPath("$.events[0].action").value("UPDATE"))
                .andExpect(jsonPath("$.events[0].actionLabel").value("수정"))
                .andExpect(jsonPath("$.events[0].storageBefore").value("FRIDGE"))
                .andExpect(jsonPath("$.events[0].storageBeforeLabel").value("냉장실"))
                .andExpect(jsonPath("$.events[0].storageAfter").value("ROOM"))
                .andExpect(jsonPath("$.events[0].storageAfterLabel").value("실온"))
                .andExpect(jsonPath("$.events[0].changes[*].label", hasItem("보관 위치")))
                .andExpect(jsonPath("$.events[0].cancellable").value(false))
                .andExpect(jsonPath("$.quantity.cancellable").value(false));
    }

    @Test void historyOfDepletedItemKeepsItsConsumption() throws Exception {
        long id = registerAndRead(food("감자", "FRIDGE", "2", "개", null));
        long version = detail(id).path("quantity").path("version").asLong();
        mvc.perform(api(post("/api/v1/inventory/" + id + "/quantity")).content("""
                        {"action":"CONSUME","version":%d,"quantity":2}
                        """.formatted(version)))
                .andExpect(status().isOk());

        mvc.perform(api(get("/api/v1/inventory/" + id + "/history")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEPLETED"))
                .andExpect(jsonPath("$.quantity.cancellable").value(true))
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.events[0].action").value("CONSUME"))
                .andExpect(jsonPath("$.events[0].changeText").value("-2개"))
                .andExpect(jsonPath("$.events[0].remainingText").value("0개"))
                .andExpect(jsonPath("$.events[0].cancellable").value(true));
    }

    @Test void historyIncludesTheCookingThatUsedTheItem() throws Exception {
        long potato = registerAndRead(food("감자", "FRIDGE", "3", "개", null));
        long version = json.readTree(mvc.perform(api(get("/api/v1/cooking/choices")))
                        .andReturn().getResponse().getContentAsString())
                .get(0).path("version").asLong();
        String cookingId = json.readTree(mvc.perform(api(post("/api/v1/cooking")).content("""
                        {"foodName":"카레","quantityAmount":2,"quantityUnit":"인분","storageType":"FRIDGE",
                         "cookedAt":"%s","categoryMajorCode":"dish","categoryMinorCode":"dish_soup",
                         "ingredients":[{"foodId":%d,"version":%d,"amount":1}]}
                        """.formatted(LocalDate.now().toString(), potato, version)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("cooking").path("id").asText();

        mvc.perform(api(get("/api/v1/inventory/" + potato + "/history")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].action").value("COOK_OUT"))
                .andExpect(jsonPath("$.events[0].actionLabel").value("요리"))
                .andExpect(jsonPath("$.events[0].cookingId").value(cookingId))
                .andExpect(jsonPath("$.events[0].changeText").value("-1개"))
                .andExpect(jsonPath("$.events[0].remainingText").value("2개"));
    }

    @Test void historyNeedsTheTokenAndHidesOtherAccountsItems() throws Exception {
        mvc.perform(get("/api/v1/inventory/1/history"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
        long foreign = foreignItem();
        mvc.perform(api(get("/api/v1/inventory/" + foreign + "/history")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(api(get("/api/v1/inventory/999999/history")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    private void assertThatCount(String sql, int expected) {
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(sql, Integer.class)).isEqualTo(expected);
    }

    @Test void unknownApiPathAndUnsupportedMethodKeepHttpStatuses() throws Exception {
        // 매핑 단계에서 끝나는 오류는 컨트롤러 어드바이스 범위 밖이라 앱 공통 오류 응답을 쓴다(상태 코드만 같다).
        mvc.perform(api(get("/api/v1/unknown"))).andExpect(status().isNotFound());
        mvc.perform(api(delete("/api/v1/categories"))).andExpect(status().isMethodNotAllowed());
        // 컨트롤러에 도달한 잘못된 경로 변수는 JSON 오류 본문을 쓴다.
        mvc.perform(api(get("/api/v1/inventory/abc"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        mvc.perform(api(get("/api/v1/categories"))).andExpect(jsonPath("$.majors").isArray());
    }
}
