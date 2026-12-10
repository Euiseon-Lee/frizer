package com.euiseon.friger.history.dao;

import com.euiseon.friger.history.entity.FoodHistory;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface HistoryDao {
    default int insert(FoodHistory history) { return insertWithCategory(history, null, null); }
    int insertWithCategory(@org.apache.ibatis.annotations.Param("history") FoodHistory history,
            @org.apache.ibatis.annotations.Param("categoryBefore") com.euiseon.friger.inventory.entity.FoodMaster categoryBefore,
            @org.apache.ibatis.annotations.Param("categoryAfter") com.euiseon.friger.inventory.entity.FoodMaster categoryAfter);
    int insertUpdate(@org.apache.ibatis.annotations.Param("history") FoodHistory history,
                     @org.apache.ibatis.annotations.Param("before") com.euiseon.friger.inventory.entity.FoodItem before,
                     @org.apache.ibatis.annotations.Param("after") com.euiseon.friger.inventory.entity.FoodItem after,
                     @org.apache.ibatis.annotations.Param("categoryBefore") com.euiseon.friger.inventory.entity.FoodMaster categoryBefore,
                     @org.apache.ibatis.annotations.Param("categoryAfter") com.euiseon.friger.inventory.entity.FoodMaster categoryAfter);
    default java.util.List<com.euiseon.friger.history.dto.HistoryEntry> findRecent(int limit) {
        return findEntries(limit, "");
    }
    default java.util.List<com.euiseon.friger.history.dto.HistoryEntry> findEntries(Integer limit, String query) {
        return findFiltered(limit, query, null, null);
    }
    java.util.List<com.euiseon.friger.history.dto.HistoryEntry> findFiltered(
            @org.apache.ibatis.annotations.Param("limit") Integer limit,
            @org.apache.ibatis.annotations.Param("query") String query,
            @org.apache.ibatis.annotations.Param("from") java.time.OffsetDateTime from,
            @org.apache.ibatis.annotations.Param("until") java.time.OffsetDateTime until);

    /**
     * 한 구매 항목의 모든 기록(등록·수정·소비·폐기·취소·분리·요리·병합)을 최신 순으로 준다.
     * 히스토리 화면은 목록을 간결하게 하려고 분리·요리로 생긴 내부 행 일부를 감추지만,
     * 항목 하나의 이력은 그 항목에 일어난 일을 모두 보여 준다(화면의 개별 상세 이력과 같은 범위).
     */
    java.util.List<com.euiseon.friger.history.dto.HistoryEntry> findForItem(
            @org.apache.ibatis.annotations.Param("foodId") long foodId);
}
