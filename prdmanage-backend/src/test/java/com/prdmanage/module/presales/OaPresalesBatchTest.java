package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.Status.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.module.issue.OaWorkflowClient;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class OaPresalesBatchTest {
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    @Test
    void serviceDatesAreSourceOnlyAndPreserveClearsAcrossReplays() {
        for (var flow : java.util.List.of(PresalesTypes.Workflow.SER01, PresalesTypes.Workflow.SER02)) {
            var missing = JSON.objectNode().put("DANH", "S-006");
            var valid = missing.deepCopy().put("yujwcrq", "2026-12-15");
            var duplicate = missing.deepCopy().put("YUJWCRQ", "2026-12-15");
            var clear = missing.deepCopy().putNull("YUJWCRQ");
            var source = grouped(flow, valid, duplicate);
            var date = LocalDate.of(2026, 12, 15);
            assertThat(source.workflow()).isEqualTo(flow);
            assertThat(source.rows().get(0).path("YUJWCRQ").asText()).isEqualTo(date.toString());
            assertThat(source.expectedDate().value()).isEqualTo(date);
            assertThat(grouped(flow, missing).digest()).isNotEqualTo(grouped(flow, clear).digest());
            assertThat(grouped(flow, valid).digest()).isNotEqualTo(grouped(flow, clear).digest())
                    .isEqualTo(grouped(flow, duplicate).digest());
            assertThat(grouped(flow, valid, missing).expectedDate().value()).isEqualTo(date);
            assertThat(grouped(flow, valid, clear).expectedDate().invalid()).isTrue();
            assertThat(grouped(flow, valid, duplicate.deepCopy().put("YUJWCRQ", "2026-12-14")).expectedDate().invalid()).isTrue();
            assertThat(grouped(flow, valid.deepCopy().put("YUJWCRQ", "2026-12-16")).expectedDate().invalid()).isTrue();
            for (var bad : java.util.List.of("2026-02-30", "2026-2-3", "2026-12-15 01:02:03")) {
                assertThat(grouped(flow, missing.deepCopy().put("YUJWCRQ", bad)).expectedDate().invalid()).isTrue();
            }
        }
    }

    private static OaPresalesBatch.Item grouped(PresalesTypes.Workflow flow, ObjectNode... records) {
        var rows = JSON.arrayNode();
        for (var row : records) rows.add(row);
        return OaPresalesBatch.group(rows, new OaWorkflowClient.Token(), flow).getFirst();
    }

    @Test
    void groupsByTrimmedNumberAndHashesEveryContractField() {
        var row = sample();
        var hash = item(row).digest();
        for (String field : OaPresalesBatch.FIELDS) {
            var changed = row.deepCopy().put(field, "change");
            assertThat(item(changed).digest()).as(field).isNotEqualTo(hash);
        }
        var swapped = row.deepCopy().put("QICR", "另一位起草人");
        assertThat(item(row, swapped).digest()).isEqualTo(item(swapped, row).digest());
        assertThat(item(row.deepCopy().put("IGNORED", "extra")).digest()).isEqualTo(hash);
        assertThat(item(row).danh()).isEqualTo("SER01-20261128-0021");
        assertThat(item(row, swapped).numbers()).containsExactly(1, 2);
        assertThat(item(row, swapped).differentRows()).isTrue();
    }

    @Test
    void stripsRemarksBeforeNormalizingAndDeduplicatesOwners() {
        var row = sample().put("SHENQR", "李　验（部门）(另名)　")
                .put("RENWCLR", "林验（甲，乙），林验(3)、李　验；王验\r\n（空人）");
        assertThat(item(row).applicant().value()).isEqualTo("李 验");
        assertThat(item(row).owners().names()).containsExactlyInAnyOrder("林验", "李 验", "王验");
        assertThat(item(row).owners().invalid()).isTrue();
        assertThat(item(row.put("SHENQR", "（空人）")).applicant().invalid()).isTrue();
        assertThat(item(row.put("SHENQR", "界".repeat(121))).applicant().invalid()).isTrue();
        assertThat(item(row.put("RENWCLR", "")).owners().provided()).isFalse();
    }

    @Test
    void mapsTitleAndTwoDistinctRichTextResults() {
        var row = sample().put("KEFXQMS", "验证标题。<br>后续内容 &amp; 合成")
                .put("YIJIAN_RWFZR", "<p style='color:black'>验证意见</p>")
                .put("BAOGAO1", "验证报告<br>另一行").put("KEHMC", "　某｜馆  ");
        var item = item(row);
        assertThat(item.requirement().title()).startsWith("验证标题");
        assertThat(item.requirement().html()).contains("后续内容 &amp; 合成").doesNotContain("style=");
        assertThat(item.rich("YIJIAN_RWFZR").value()).isEqualTo("<p>验证意见</p>");
        assertThat(item.rich("BAOGAO1").value()).isEqualTo("<p>验证报告<br>另一行</p>");
        assertThat(item.projectName().value()).isEqualTo("某馆");
    }

    @Test
    void evaluatesArchiveDateAndHistoricalReopeningSeparatelyFromOwnerAssignment() {
        var row = sample().put("LIUCZT", "未归档").put("GUIDRQ", "");
        LocalDate past = LocalDate.of(2026, 11, 24);
        assertThat(OaPresalesLifecycle.evaluate(item(row), CLOSED, past, true))
                .isEqualTo(new OaPresalesLifecycle(IN_PROGRESS, null, false));
        assertThat(OaPresalesLifecycle.evaluate(item(row), CLOSED, past, false))
                .isEqualTo(new OaPresalesLifecycle(CLOSED, past, false));
        assertThat(OaPresalesLifecycle.evaluate(item(row), null, null, false))
                .isEqualTo(new OaPresalesLifecycle(UNASSIGNED, null, false));
        assertThat(OaPresalesLifecycle.evaluate(item(row.put("GUIDRQ", "2026-11-24")), null, null, true))
                .isEqualTo(new OaPresalesLifecycle(CLOSED, past, true));
        assertThat(OaPresalesLifecycle.evaluate(item(row.put("LIUCZT", "已归档")), null, null, true))
                .isEqualTo(new OaPresalesLifecycle(CLOSED, past, false));
        assertThat(OaPresalesLifecycle.evaluate(item(row.put("GUIDRQ", "")), RESOLVED, past, true))
                .isEqualTo(new OaPresalesLifecycle(RESOLVED, past, true));
        assertThat(OaPresalesLifecycle.evaluate(item(row.put("GUIDRQ", "2026-02-30")), null, null, false))
                .isEqualTo(new OaPresalesLifecycle(UNASSIGNED, null, true));
    }

    @Test
    void workflowFieldsAreNormalizedWithoutTreatingNodeTimesAsCompletion() {
        var row = JSON.objectNode().put("danh", "C-01").put("renwumc", "工作任务名称")
                .put("zerenren", "张三").put("renwums", "说明").put("shijiwcsj", "2026-12-04 13:00:00")
                .put("jihuawcrq", "2026-12-03").put("guidrq", "2026-12-08");
        var token = new OaWorkflowClient.Token();
        var item = OaPresalesBatch.group(JSON.arrayNode().add(row), token, PresalesTypes.Workflow.COM04).getFirst();
        assertThat(item.requirement().title()).isEqualTo("工作任务名称");
        assertThat(item.owners().names()).containsExactly("张三");
        assertThat(item.expectedDate().value()).isEqualTo(LocalDate.parse("2026-12-03"));
        assertThat(OaPresalesLifecycle.evaluate(item, null, null, true).actualCompletionDate())
                .isEqualTo(LocalDate.parse("2026-12-04"));
        row = JSON.objectNode().put("DANH", "C-01").put("TIJSJ", "2026-12-06")
                .put("JIHRJDZRQ", "2026-12-12").put("RUANJFZR", "李四");
        item = OaPresalesBatch.group(JSON.arrayNode().add(row), token, PresalesTypes.Workflow.BSAL05).getFirst();
        assertThat(item.expectedDate().value()).isEqualTo(LocalDate.parse("2026-12-12"));
        assertThat(OaPresalesLifecycle.evaluate(item, null, null, true).actualCompletionDate()).isNull();
        assertThat(item.owners().names()).containsExactly("李四");
        assertThat(item(sample()).digest()).isEqualTo(item(sample().put("TJRQ05", "changed")).digest());
    }

    private static ObjectNode sample() {
        var row = JSON.objectNode();
        OaPresalesBatch.FIELDS.forEach(field -> row.put(field, ""));
        return row.put("DANH", "　SER01-20261128-0021 ");
    }

    private static OaPresalesBatch.Item item(ObjectNode... records) {
        var rows = JSON.arrayNode();
        for (var row : records) rows.add(row);
        return OaPresalesBatch.group(rows, new OaWorkflowClient.Token()).getFirst();
    }
}
