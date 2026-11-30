package com.prdmanage.module.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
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
import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PresalesTrendAnalyticsTest {
    private static final String PATH = "/api/analytics/presales-trends";
    private static final CurrentUser READER = new CurrentUser(301, "reader", "普通用户", false);
    private MockMvc mvc;
    private SqlParameterSource aggregateParams;

    @BeforeEach
    void setUp() {
        var clock = new BusinessClock() {
            @Override public LocalDate businessDate() { return LocalDate.of(2026, 11, 30); }
        };
        var access = new ObjectAccessService(null, null, null) {
            @Override public SqlScope scope(CurrentUser actor, TargetType type, String alias) {
                assertThat(actor).isEqualTo(READER);
                assertThat(type).isEqualTo(TargetType.PRESALES_SUPPORT);
                assertThat(alias).isEqualTo("i");
                return new SqlScope("i.proposed_by=:actor", Map.of("actor", actor.id()));
            }
        };
        var service = new AnalyticsService(clock, new AnalyticsMapper(JdbcClient.create(jdbc()), access));
        mvc = MockMvcBuilders.standaloneSetup(new AnalyticsController(service))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new ApiExceptionHandler(new ApiErrors(new ObjectMapper())))
                .addFilters(new RequestIds()).build();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(READER, null, List.of()));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void defaultsToAlignedMonthlyComparisonAndFourStateSeries() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availableYears").value(contains(2026, 2025, 2024, 2023, 2022, 2021, 2018)))
                .andExpect(jsonPath("$.data.volume.granularity").value("MONTH"))
                .andExpect(jsonPath("$.data.volume.points.length()").value(12))
                .andExpect(jsonPath("$.data.volume.points[0].period").value("2026-01"))
                .andExpect(jsonPath("$.data.volume.points[0].axisLabel").value("1月"))
                .andExpect(jsonPath("$.data.volume.points[0].currentCount").value(5))
                .andExpect(jsonPath("$.data.volume.points[0].previousPeriod").value("2025-01"))
                .andExpect(jsonPath("$.data.volume.points[0].previousCount").value(6))
                .andExpect(jsonPath("$.data.volume.points[11].currentCount").value(0))
                .andExpect(jsonPath("$.data.byStatus[*].status")
                        .value(contains("UNASSIGNED", "IN_PROGRESS", "RESOLVED", "CLOSED")))
                .andExpect(jsonPath("$.data.byStatus[*].total").value(contains(2, 3, 4, 0)))
                .andExpect(jsonPath("$.data.byStatus[2].points[1].count").value(4));
        assertThat(aggregateParams.getValue("volumeFrom")).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(aggregateParams.getValue("statusFrom")).isEqualTo(LocalDate.of(2026, 1, 1));
    }

    @Test
    void buildsFiveYearWindowsAndKeepsSelectorsIndependent() throws Exception {
        mvc.perform(get(PATH).param("volumeGranularity", "YEAR").param("volumeYear", "2026")
                        .param("statusGranularity", "YEAR").param("statusYear", "2025"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.volume.points[*].period")
                        .value(contains("2022", "2023", "2024", "2025", "2026")))
                .andExpect(jsonPath("$.data.volume.points[*].previousCount").value(contains(8, 0, 0, 0, 6)))
                .andExpect(jsonPath("$.data.volume.points[4].currentCount").value(9))
                .andExpect(jsonPath("$.data.statusYear").value(2025))
                .andExpect(jsonPath("$.data.byStatus[3].points[*].period")
                        .value(contains("2021", "2022", "2023", "2024", "2025")))
                .andExpect(jsonPath("$.data.byStatus[3].points[*].count").value(contains(8, 0, 0, 0, 6)))
                .andExpect(jsonPath("$.data.byStatus[3].total").value(14));
        assertThat(aggregateParams.getValue("volumeFrom")).isEqualTo(LocalDate.of(2021, 1, 1));
        assertThat(aggregateParams.getValue("volumeTo")).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(aggregateParams.getValue("statusTo")).isEqualTo(LocalDate.of(2025, 12, 31));
    }

    @ParameterizedTest
    @CsvSource({"volumeGranularity,WEEK", "statusGranularity,quarter", "volumeYear,999", "statusYear,10000"})
    void invalidParametersReturn422(String field, String value) throws Exception {
        mvc.perform(get(PATH).param(field, value)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.data.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.data.fieldErrors." + field).exists());
        assertThat(aggregateParams).isNull();
    }

    private NamedParameterJdbcOperations jdbc() {
        return (NamedParameterJdbcOperations) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{NamedParameterJdbcOperations.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getJdbcOperations")) return null;
                    if (!method.getName().equals("query") || !(args[2] instanceof RowMapper<?> mapper)) {
                        throw new AssertionError("Unexpected JDBC method: " + method.getName());
                    }
                    var sql = ((String) args[0]).replaceAll("\\s+", " ");
                    var params = (SqlParameterSource) args[1];
                    assertThat(sql).contains("FROM t_presales_support i WHERE (i.proposed_by=:scope_i_actor)");
                    assertThat(params.getValue("scope_i_actor")).isEqualTo(READER.id());
                    if (sql.startsWith("SELECT DISTINCT YEAR(i.proposed_on)")) return List.of(2018, 2021, 2025, 2026);
                    assertThat(sql).contains("i.proposed_on BETWEEN :volumeFrom AND :volumeTo",
                            "i.proposed_on BETWEEN :statusFrom AND :statusTo",
                            "GROUP BY period_year, period_month, i.status");
                    aggregateParams = params;
                    return List.of(mapper.mapRow(count(2021, 1, "CLOSED", 8), 0),
                            mapper.mapRow(count(2025, 1, "CLOSED", 6), 1),
                            mapper.mapRow(count(2026, 1, "UNASSIGNED", 2), 2),
                            mapper.mapRow(count(2026, 1, "IN_PROGRESS", 3), 3),
                            mapper.mapRow(count(2026, 2, "RESOLVED", 4), 4));
                });
    }

    private static ResultSet count(int year, int month, String status, int total) {
        var columns = Map.of("period_year", year, "period_month", month, "status", status, "total_count", total);
        return (ResultSet) Proxy.newProxyInstance(PresalesTrendAnalyticsTest.class.getClassLoader(),
                new Class<?>[]{ResultSet.class}, (proxy, method, args) -> columns.get(args[0]));
    }
}
