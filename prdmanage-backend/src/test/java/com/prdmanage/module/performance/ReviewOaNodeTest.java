package com.prdmanage.module.performance;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.module.performance.review.ReviewOaEvidence;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ReviewOaNodeTest {
    @ParameterizedTest
    @CsvSource({"SER01,06任务关闭,TJRQ05D","SER02,08任务关闭审批,TJRQ05"})
    void dateAnomalyCannotReplaceNodeOrCompletionEvidence(String flow,String node,String field) {
        var rows=JsonNodeFactory.instance.arrayNode();
        rows.addObject().put("NODENAME",node).put(field,"2026-12-17").put("YUJWCRQ","2026-02-30");
        var expected=com.prdmanage.common.OaExpectedDate.resolve(rows,LocalDate.parse("2026-12-15"));
        assertThat(expected.state()).isEqualTo("INVALID");
        assertThat(expected.date()).isEqualTo("2026-12-15");
        assertThat(ReviewOaEvidence.parse(flow,rows).completedOn()).isEqualTo("2026-12-17");
        assertThat(ReviewOaEvidence.parse(flow,rows).planOn()).isNull();
        rows.addObject().put("NODENAME","00结束");
        assertThat(ReviewOaEvidence.parse(flow,rows).quality()).isEqualTo("CONFLICT");
        assertThat(com.prdmanage.common.OaExpectedDate.resolve(rows,null).date()).isNull();
    }

    @ParameterizedTest
    @CsvSource({
        "BSAL05,06 软件处理,WORKING",
        "BSAL05,07 软件归档,DONE",
        "BSAL05,08　到货验收,DONE",
        "BSCM04,04 问题处理,WORKING",
        "BSCM04,05 归档确认,DONE",
        "SER01,05D 工程师处理,WORKING",
        "SER01,05D工程师处理（图书）,WORKING",
        "SER01,05D 工程师处理（图书）,WORKING",
        "SER02,05D工程师处理（图书）,UNASSIGNED",
        "SER01,05工程师处理,UNASSIGNED",
        "SER01,05D工程师处理（其他）,UNASSIGNED",
        "SER01,05 D工程师处理,UNASSIGNED",
        "BSCM04,[X]06 问题处理完成,UNASSIGNED",
        "BSCM04,4 问题处理,UNASSIGNED",
        "BSCM04,04 问题处理完成,UNASSIGNED",
        "BSCM04,04 问题 处理,UNASSIGNED",
        "COM04,02  任务确认与处理,WORKING",
        "SER02,00 结束,DONE"
    })
    void parsesOnlyDeclaredNodesAndRetainsSource(String type, String node, String quality) {
        var rows = JsonNodeFactory.instance.arrayNode();
        rows.addObject().put("NODENAME", node);
        var fact = ReviewOaEvidence.parse(type, rows);
        assertThat(fact.quality()).isEqualTo(quality);
        assertThat(fact.node()).isEqualTo(node);
    }

    @Test
    void oldFactsChangeClassificationOnlyWhenUnassignedAndUnambiguous() {
        assertThat(ReviewOaEvidence.effectiveQuality("BSCM04","04 问题处理","UNASSIGNED")).isEqualTo("WORKING");
        assertThat(ReviewOaEvidence.effectiveQuality("BSAL05","07 软件归档","UNASSIGNED")).isEqualTo("DONE");
        assertThat(ReviewOaEvidence.effectiveQuality("SER01","05D工程师处理（图书）","UNASSIGNED")).isEqualTo("WORKING");
        assertThat(ReviewOaEvidence.effectiveQuality("SER01","05D工程师处理（图书）","CONFLICT")).isEqualTo("CONFLICT");
        assertThat(ReviewOaEvidence.effectiveQuality("BSCM04",null,"MISSING_NODE")).isEqualTo("MISSING_NODE");
    }

    @Test
    void confirmedLibraryAliasRemainsOpenEvenIfASubmissionIsPresent() {
        var rows = JsonNodeFactory.instance.arrayNode();
        rows.addObject().put("NODENAME","05D工程师处理（图书）").put("TJRQ05D","2026-12-03");
        rows.addObject().put("NODENAME","05D工程师处理");
        var fact = ReviewOaEvidence.parse("SER01",rows);
        assertThat(fact.quality()).isEqualTo("WORKING");
        assertThat(fact.completedAt()).isNull();
    }

    @Test
    void equivalentSpacesAreNotConflictsButDifferentNodesAre() {
        var rows = JsonNodeFactory.instance.arrayNode();
        rows.addObject().put("nodename","07 软件归档").put("TIJSJ","2026-12-01");
        rows.addObject().put("NODENAME","07软件归档");
        var fact = ReviewOaEvidence.parse("BSAL05", rows);
        assertThat(fact.quality()).isEqualTo("DONE");
        assertThat(fact.completedOn()).isEqualTo(LocalDate.of(2026,12,1));
        rows.addObject().put("NODENAME","08到货验收");
        assertThat(ReviewOaEvidence.parse("BSAL05",rows).quality()).isEqualTo("CONFLICT");
    }
}
