package com.prdmanage.module.analytics;

import static com.prdmanage.module.analytics.AnalyticsTypes.RankingSort;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiErrors;
import com.prdmanage.common.ApiExceptionHandler;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.RequestIds;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PresalesAnalyticsTest {
    private static final LocalDate DAY = LocalDate.of(2028, 2, 29);
    private static final CurrentUser READER = new CurrentUser(301, "reader", "普通用户", false);
    private final List<TargetType> scopedTypes = new ArrayList<>();
    private Query query;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var clock = new BusinessClock() {
            @Override
            public LocalDate businessDate() {
                return DAY;
            }
        };
        var service = new AnalyticsService(clock, new AnalyticsMapper(JdbcClient.create(rankingJdbc()), readerScope()));
        mvc = MockMvcBuilders.standaloneSetup(new AnalyticsController(service))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new ApiExceptionHandler(new ApiErrors(new ObjectMapper())))
                .addFilters(new RequestIds())
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(READER, null, List.of()));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @MethodSource("rankingCases")
    void ranksPresalesWithinTheVisibleScope(Dimension dimension, RankingSort sort) throws Exception {
        mvc.perform(get(dimension.path()).param(dimension.parameter(), dimension.type().name())
                        .param("sortBy", sort.name()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sortBy").value(sort.name()))
                .andExpect(jsonPath("$.data.items[0].targetNo").value("T-01"))
                .andExpect(jsonPath("$.data.items[0].totalCount").value(6))
                .andExpect(jsonPath("$.data.items[0].lastYearCount").value(4))
                .andExpect(jsonPath("$.data.items[0].last3MonthsCount").value(2));
        assertQuery(dimension, sort);
    }

    @ParameterizedTest
    @MethodSource("defaultDimensions")
    void defaultsToTotalRanking(Dimension dimension) throws Exception {
        mvc.perform(get(dimension.path()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sortBy").value("TOTAL"))
                .andExpect(jsonPath("$.data.items[0].totalCount").value(6));
        assertQuery(dimension, RankingSort.TOTAL);
    }

    @ParameterizedTest
    @CsvSource({
        "project-presales, projectType, HARDWARE_PRODUCT",
        "product-presales, productType, INTEGRATION_PROJECT",
        "project-presales, sortBy, UNSUPPORTED",
        "product-presales, sortBy, UNSUPPORTED"
    })
    void rejectsUnsupportedValues(String path, String field, String value) throws Exception {
        mvc.perform(get("/api/analytics/" + path).param(field, value))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.data.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.data.fieldErrors." + field).exists());
        assertThat(query).isNull();
        assertThat(scopedTypes).isEmpty();
    }

    private ObjectAccessService readerScope() {
        return new ObjectAccessService(null, null, null) {
            @Override
            public SqlScope scope(CurrentUser actor, TargetType type, String alias) {
                assertThat(actor).isEqualTo(READER);
                scopedTypes.add(type);
                return switch (alias) {
                    case "i" -> new SqlScope("i.proposed_by=:actor", Map.of("actor", READER.id()));
                    case "o" -> new SqlScope("o.id>=:actor", Map.of("actor", 506L));
                    case "parent" -> new SqlScope("parent.id>=:actor", Map.of("actor", 608L));
                    default -> throw new AssertionError("Unexpected SQL alias: " + alias);
                };
            }
        };
    }

    private NamedParameterJdbcOperations rankingJdbc() {
        return proxy(NamedParameterJdbcOperations.class, (proxy, method, args) -> {
            if ("getJdbcOperations".equals(method.getName())) {
                return null;
            }
            if ("query".equals(method.getName()) && args[2] instanceof RowMapper<?> mapper) {
                query = new Query((String) args[0], (SqlParameterSource) args[1]);
                return List.of(mapper.mapRow(rankingRow(), 0));
            }
            throw new AssertionError("Unexpected JDBC method: " + method.getName());
        });
    }

    private void assertQuery(Dimension dimension, RankingSort sort) {
        assertThat(query).isNotNull();
        String sql = query.sql();
        SqlParameterSource params = query.parameters();
        String selected = switch (sort) {
            case TOTAL -> "total_count";
            case LAST_YEAR -> "last_year_count";
            case LAST_3_MONTHS -> "last_3_months_count";
        };
        assertThat(sql).contains("FROM t_presales_support i JOIN " + dimension.table() + " o ON o.id=i." + dimension.link(),
                "i.proposed_on BETWEEN :lastYearFrom AND :today",
                "i.proposed_on BETWEEN :last3MonthsFrom AND :today",
                "WHERE (i.proposed_by=:scope_i_actor) AND i.workflow_type='SER01' AND (o.id>=:scope_o_actor)",
                "HAVING " + selected + ">0", "ORDER BY " + selected + " DESC", "target_id ASC", "LIMIT 10");
        assertThat(params.getValue("scope_i_actor")).isEqualTo(READER.id());
        assertThat(params.getValue("scope_o_actor")).isEqualTo(506L);
        assertThat(params.getValue("today")).isEqualTo(DAY);
        assertThat(params.getValue("lastYearFrom")).isEqualTo(LocalDate.of(2027, 3, 1));
        assertThat(params.getValue("last3MonthsFrom")).isEqualTo(LocalDate.of(2027, 11, 30));
        if (dimension.type() == TargetType.RD_PROJECT) {
            assertThat(sql).startsWith("WITH RECURSIVE project_tree")
                    .contains("JOIN project_tree tree ON tree.id=o.id");
        }
        if (dimension.type() == TargetType.DEVICE_MODEL) {
            assertThat(sql).contains("LEFT JOIN t_product parent ON parent.id=o.product_id AND (parent.id>=:scope_parent_actor)");
            assertThat(params.getValue("scope_parent_actor")).isEqualTo(608L);
            assertThat(scopedTypes).containsExactly(TargetType.PRESALES_SUPPORT, dimension.type(), TargetType.HARDWARE_PRODUCT);
        } else {
            assertThat(scopedTypes).containsExactly(TargetType.PRESALES_SUPPORT, dimension.type());
        }
    }

    private static ResultSet rankingRow() {
        var values = Map.of("target_id", 901L, "target_no", "T-01", "target_name", "排行样本",
                "secondary_label", "", "archived_or_disabled", false, "total_count", 6,
                "last_year_count", 4, "last_3_months_count", 2);
        return proxy(ResultSet.class, (proxy, method, args) -> values.get(args[0]));
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static Stream<Arguments> rankingCases() {
        return dimensions().flatMap(dimension -> Arrays.stream(RankingSort.values()).map(sort -> arguments(dimension, sort)));
    }

    private static Stream<Dimension> defaultDimensions() {
        return dimensions().filter(dimension -> dimension.type() == TargetType.INTEGRATION_PROJECT
                || dimension.type() == TargetType.HARDWARE_PRODUCT);
    }

    private static Stream<Dimension> dimensions() {
        return Stream.of(
                new Dimension("project", TargetType.INTEGRATION_PROJECT, "t_integration_project", "integration_project_id"),
                new Dimension("project", TargetType.RD_PROJECT, "t_rd_project", "rd_project_id"),
                new Dimension("product", TargetType.HARDWARE_PRODUCT, "t_product", "product_id"),
                new Dimension("product", TargetType.SOFTWARE_PRODUCT, "t_software_product", "software_product_id"),
                new Dimension("product", TargetType.DEVICE_MODEL, "t_device_model", "device_model_id"));
    }

    private record Dimension(String category, TargetType type, String table, String link) {
        String path() { return "/api/analytics/" + category + "-presales"; }

        String parameter() { return category + "Type"; }
    }

    private record Query(String sql, SqlParameterSource parameters) {
    }
}
