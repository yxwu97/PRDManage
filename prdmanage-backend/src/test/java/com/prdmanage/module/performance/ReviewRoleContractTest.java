package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.module.performance.review.ReviewWriteGuard;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
@Import(PerformanceIntegrationTest.FixedClock.class)
class ReviewRoleContractTest extends ReviewAdjustmentFixture {
    private static final String ROLES="/api/performance/review-roles";
    private static final String LOOKUP=ROLES+"/members?userId="+MEMBER;
    private static final String HISTORY=ROLES+"/changes?userId="+MEMBER;
    @Autowired ReviewWriteGuard guard;

    private ObjectNode command(String id) throws Exception {
        var member=(ObjectNode)read(LOOKUP).required("items").get(0);
        var body=json.createObjectNode().put("requestId",id);
        body.putArray("changes").addObject().put("userId",MEMBER).put("version",member.path("version").asText())
                .put("roleCode","RD_MEMBER");
        body.set("editContext",member.retain("mode","effectiveMonth","cutoverVersion"));
        return body;
    }

    private JsonNode send(Object body,int code) throws Exception {
        var result=mvc.perform(post(ROLES+"/members").contentType("application/json")
                .content(json.writeValueAsBytes(body))).andExpect(status().is(code)).andReturn().getResponse();
        return json.readTree(result.getContentAsByteArray()).path("data");
    }

    @Test void immediateAssignmentHistoryExplicitCancelAndPermissions() throws Exception {
        assertThat(read(ROLES).size()).isEqualTo(4);
        assertThat(read(HISTORY).path("total").asInt(-1)).isZero();
        var body=command("first");
        var data=send(body,200);
        assertThat(data.get(0).path("effectiveMonth").asText()).isEqualTo("2026-11");
        assertThat(data.get(0).path("roleCode").asText()).isEqualTo("RD_MEMBER");
        assertThat(send(body,200)).isEqualTo(data);
        assertThat(read(LOOKUP+"&roleCode=RD_MEMBER").path("total").asInt()).isOne();
        var clear=command("clear");
        ((ObjectNode)clear.path("changes").get(0)).putNull("roleCode");
        send(clear,200);
        assertThat(read(LOOKUP+"&roleCode=UNASSIGNED").path("total").asInt()).isOne();
        var page=read(HISTORY+"&month=2026-11&pageNum=1&pageSize=10");
        assertThat(page.path("total").asInt()).isEqualTo(2);
        var item=page.path("items").get(0);
        assertThat(item.path("userId").asText()).isEqualTo(MEMBER);
        assertThat(item.path("beforeRoleCode").asText()).isEqualTo("RD_MEMBER");
        assertThat(item.path("afterRoleCode").isNull()).isTrue();
        assertThat(item.path("actorId").asText()).isEqualTo(Long.toString(ADMIN.id()));
        assertThat(item.path("changedAt").asText()).endsWith("Z");
        authenticate(LEAD);
        for(var url:List.of(ROLES,LOOKUP,HISTORY)) reject(url,403);
        send(body,403);
    }

    @Test void rejectedBatchNeverWritesAssignmentOrAudit() throws Exception {
        reject(ROLES+"/changes",422);
        reject(ROLES+"/changes?userId=no",422);
        reject(HISTORY+"&month=2026-13",422);
        reject(HISTORY+"&pageNum=abc",422);
        var readonly=command("history");
        var past=(ObjectNode)read(LOOKUP+"&month=2026-10").required("items").get(0);
        assertThat(past.path("mode").asText()).isEqualTo("READ_ONLY");
        readonly.set("editContext",past.retain("mode","effectiveMonth","cutoverVersion"));
        send(readonly,409);
        send(command("arbitrary").put("effectiveMonth","2026-10"),422);
        var stale=command("stale");
        stale.withArray("changes").addObject().put("userId","9651003").put("roleCode","RD_LEAD").put("version","2");
        send(stale,409);
        var absent=command("old");
        absent.remove("editContext");
        send(absent,409);
        var omitted=command("omitted");
        ((ObjectNode)omitted.path("changes").get(0)).remove("roleCode");
        send(omitted,422);
        var duplicate=command("duplicate");
        duplicate.withArray("changes").add(duplicate.path("changes").get(0));
        send(duplicate,422);
        var unknown=command("unknown");
        ((ObjectNode)unknown.path("changes").get(0)).put("userId","9651999");
        send(unknown,404);
        var invalid=command("invalid");
        ((ObjectNode)invalid.path("changes").get(0)).put("roleCode","UNKNOWN");
        send(invalid,422);
        var large=command("large");
        var changes=large.putArray("changes");
        send(large,422);
        for(int i=0;i<101;i++)changes.addObject().put("userId",Integer.toString(i+500000))
                .put("roleCode","RD_MEMBER").put("version","0");
        send(large,422);
        assertThat(read(HISTORY).path("total").asInt(-1)).isZero();
        assertThat(read(LOOKUP).path("items").get(0).path("version").asText()).isEqualTo("0");
    }

    @Test void legacyReceiptCanOnlyBeReplayedWithItsExactOriginalContent() throws Exception {
        var old=Map.of("requestId","legacy","changes",List.of(Map.of(
                "userId",MEMBER,"roleCode","RD_MEMBER","version","0")));
        guard.once(ADMIN,"ROLE_ASSIGN","members","legacy",old,()->List.of(Map.of(
                "userId",Long.parseLong(MEMBER),"next","RD_MEMBER","month","2025-12","version",1)));
        var receipt=send(old,200).get(0);
        assertThat(receipt.path("nextRoleCode").asText()).isEqualTo("RD_MEMBER");
        assertThat(receipt.path("effectiveMonth").asText()).isEqualTo("2025-12");
        send(command("legacy"),409);
        assertThat(read(HISTORY).path("total").asInt(-1)).isZero();
    }
}
