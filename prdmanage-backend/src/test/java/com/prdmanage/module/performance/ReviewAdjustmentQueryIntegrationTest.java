package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewAdjustmentQueryIntegrationTest extends ReviewAdjustmentFixture {
    @Test void oneOrderingAcrossSevenIndicatorsAndOverdueTasksOnly() throws Exception {
        long id=9651060;
        for (String type:List.of("COM04","SER01","SER02","BSCM04","BSAL05","RD_TASK"))
            task(id++,type,"987","INCLUDED",2);
        task(id++,"COM04","002","EXCLUDED",3);
        task(id++,"SER02","003","PENDING",1);
        task(id,"SER02","004","INCLUDED",0);
        event("001","STANDARD","VIOLATION");
        event("002","TRAINING","PLANNED");
        event("003","CUSTOMER","GENERAL");
        event("004","MANAGEMENT","VIOLATION");
        event("005","PROPOSAL","PROPOSAL");
        var first=read(BASE);
        assertThat(first.at("/page/total").asInt()).isEqualTo(11);
        assertThat(first.at("/page/items/0/sourceType").asText()).isEqualTo("BSAL05");
        assertThat(first.at("/page/items/0/effectiveDeduction").decimalValue()).isEqualByComparingTo("1");
        assertThat(first.at("/page/items/0/fixedDeduction").isNull()).isTrue();
        assertThat(first.at("/page/items/7/signedPoints").decimalValue()).isZero();
        var combined=new ArrayList<JsonNode>();
        first.at("/page/items").forEach(combined::add);
        read(BASE+"?revision=3&pageNum=2").at("/page/items").forEach(combined::add);
        var filtered=new ArrayList<JsonNode>();
        for (String type:List.of("SUPPORT","RD","STANDARD","TRAINING","CUSTOMER","MANAGEMENT","PROPOSAL"))
            read(BASE+"?indicator="+type).at("/page/items").forEach(filtered::add);
        assertThat(combined).hasSize(11).doesNotHaveDuplicates().containsExactlyElementsOf(filtered);
        assertThat(read(BASE+"?q=凭证").at("/page/total").asInt()).isEqualTo(5);
        assertThat(read(BASE+"?q=一般投诉").at("/page/total").asInt()).isOne();
        assertThat(read(BASE+"?q=%_").at("/page/total").asInt()).isEqualTo(6);
        assertThat(read(BASE+"?pageNum=3").at("/page/pageNum").asInt()).isEqualTo(2);
        assertThat(read(BASE+"?indicator=SUPPORT&q=unknown").path("emptyReason").asText()).isEqualTo("NO_MATCH");
    }

    @Test void independentlyBoundDepartmentScopesAndLargeStringIds() throws Exception {
        assertThat(read(BASE+"/people?q=同名").path("total").asInt()).isEqualTo(4);
        authenticate(LEAD);
        assertThat(read(BASE+"/people?q=同名").path("total").asInt()).isEqualTo(3);
        var match=read(BASE+"/people?q=adj-member");
        assertThat(match.at("/items/0/userId").textValue()).isEqualTo(MEMBER);
        assertThat(match.at("/items/0/userNo").textValue()).isEqualTo("adj-member");
        db.update("""
            UPDATE t_role_data_scope SET scope_code=IF(module_code='PERFORMANCE','DEPT_AND_SUB','DEPT_ONLY')
            WHERE role_id=9651012
            """);
        assertThat(read(BASE+"/people?q=同名").path("total").asInt()).isEqualTo(3);
        reject(BASE+"/people?userId=9651004",404);
    }
}
