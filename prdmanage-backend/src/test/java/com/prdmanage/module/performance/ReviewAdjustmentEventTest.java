package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.node.*;
import com.prdmanage.common.ApiException;
import com.prdmanage.module.performance.review.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.*;

class ReviewAdjustmentEventTest {
    private static final String ROLE="RD_MEMBER";
    private final Map<String,ReviewAdjustmentEvent> saved=new HashMap<>();
    private final ReviewEventService service=new ReviewEventService(new ReviewEventMapper(null) {
        @Override public List<ReviewAdjustmentEvent> events(long sheet,String indicator) {
            return saved.values().stream().filter(e->indicator.equals(e.indicator())).toList();
        }
        @Override public boolean exists(long sheet,Set<String> keys) {
            return !Collections.disjoint(keys,saved.keySet());
        }
        @Override public void add(long sheet,ReviewAdjustmentEvent event) { saved.put(event.eventKey(),event); }
        @Override public void edit(long sheet,ReviewAdjustmentEvent event) { saved.put(event.eventKey(),event); }
        @Override public void remove(long sheet,ReviewAdjustmentEvent event) { saved.remove(event.eventKey()); }
    });

    private ObjectNode group() {
        var group=JsonNodeFactory.instance.objectNode().put("indicator","STANDARD").put("auditVersion",2)
                .put("confirmedZero",false);
        group.putArray("events").addObject().put("eventKey","k").put("kind","VIOLATION").put("quantity",1)
                .put("provider","技术中心").put("evidenceRef","A-1").put("description","说明");
        return group;
    }

    private ObjectNode item(ObjectNode command) {
        return (ObjectNode)command.path("events").get(0);
    }

    @Test void unchangedIsNotAuditedAndEditsKeepBothValues() {
        var group=group();
        var result=service.apply(1L,ROLE,group,false);
        assertThat(result).singleElement().satisfies(change -> {
            assertThat(change.before()).isNull();
            assertThat(change.after().path("signedPoints").asInt()).isEqualTo(-3);
        });
        item(group).remove("description");
        assertThat(service.apply(1L,ROLE,group,false)).isEmpty();
        item(group).put("quantity",2);
        assertThatThrownBy(()->service.apply(1L,ROLE,group,false)).isInstanceOf(ApiException.class);
        item(group).put("description","修改");
        assertThat(service.apply(1L,ROLE,group,false)).singleElement().satisfies(change -> {
            assertThat(change.before().path("signedPoints").asInt()).isEqualTo(-3);
            assertThat(change.after().path("signedPoints").asInt()).isEqualTo(-6);
            assertThat(change.description()).isEqualTo("修改");
        });
    }

    @ParameterizedTest @ValueSource(strings={"zero","duplicate","blank","overflow","fraction","long","invalid","unknown","legacy"})
    void invalidInputDoesNotApplyPartialGroup(String pattern) {
        var group=group();
        var item=item(group);
        switch(pattern) {
            case "zero" -> item.put("eventKey","ZERO:STANDARD");
            case "duplicate" -> group.withArray("events").add(item.deepCopy());
            case "blank" -> item.put("description"," ");
            case "overflow" -> item.put("quantity",Integer.MAX_VALUE);
            case "fraction" -> item.put("quantity",1.25);
            case "long" -> item.put("evidenceRef","a".repeat(201));
            case "invalid" -> group.put("indicator","MANAGEMENT");
            case "unknown" -> item.put("userId","1");
            case "legacy" -> group.remove("auditVersion");
            default -> throw new AssertionError();
        }
        assertThatThrownBy(()->service.apply(1L,ROLE,group,false)).isInstanceOf(ApiException.class);
        assertThat(saved).isEmpty();
    }

    @Test void oldFormatCannotSilentlyRemoveRealEvents() {
        service.apply(1L,ROLE,group(),false);
        var legacy=group();
        legacy.remove("auditVersion");
        legacy.put("confirmedZero",true).putArray("events");
        assertThatThrownBy(()->service.apply(1L,ROLE,legacy,false))
            .isInstanceOf(ApiException.class).hasMessageContaining("刷新").hasMessageContaining("删除原因");
        assertThat(saved).containsOnlyKeys("k");
    }

    @Test void onlyDeletedKeysAcceptReasonsAndZeroReplacementRequiresConsent() {
        var group=group();
        service.apply(1L,ROLE,group,false);
        group.put("confirmedZero",true).putArray("events");
        assertThatThrownBy(()->service.apply(1L,ROLE,group,false)).isInstanceOf(ApiException.class);
        assertThat(saved).containsOnlyKeys("k");
        group.putArray("removalReasons").addObject().put("eventKey","k").put("reason","核实");
        assertThat(service.apply(1L,ROLE,group,false)).extracting(ReviewEventService.Change::operation)
                .containsExactly("REMOVE","ZERO");
        var cmd=JsonNodeFactory.instance.objectNode().put("operation","ADD").put("indicator","STANDARD")
                .put("description","新增");
        var item=item(group());
        item.remove(List.of("description","eventKey"));
        cmd.set("event",item);
        assertThatThrownBy(()->service.apply(1L,ROLE,cmd,true)).isInstanceOf(ApiException.class);
        assertThat(saved).containsOnlyKeys("ZERO:STANDARD");
        assertThat(service.apply(1L,ROLE,cmd.put("confirmReplaceZero",true),true))
                .extracting(ReviewEventService.Change::operation).containsExactly("CLEAR_ZERO","ADD");
        assertThat(saved).hasSize(1);
    }

    @Test void singleWriteCannotExceedTheSameFiveHundredEventLimitAsGroupSave() {
        var group=group();
        for (int index=1;index<500;index++)
            group.withArray("events").add(item(group).deepCopy().put("eventKey","item-"+index));
        assertThat(service.apply(1L,ROLE,group,false)).hasSize(500);
        var add=JsonNodeFactory.instance.objectNode().put("operation","ADD").put("indicator","STANDARD")
                .put("description","超过上限");
        var data=item(group).deepCopy();
        data.remove(List.of("eventKey","description"));
        add.set("event",data);
        assertThatThrownBy(()->service.apply(1L,ROLE,add,true)).isInstanceOf(ApiException.class);
        assertThat(saved).hasSize(500);
    }
}
