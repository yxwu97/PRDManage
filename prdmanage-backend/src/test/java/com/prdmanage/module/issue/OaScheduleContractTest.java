package com.prdmanage.module.issue;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.*;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OaScheduleContractTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void requireStrictMinuteAndDecimalVersion() throws Exception {
        for (String time : List.of("24:00", "00:60", "02:15:00", "9:00", "", " 12:00")) {
            var data=json.createObjectNode().put("enabled",true).put("dailyTime",time).put("version","0");
            assertThatThrownBy(()->OaScheduleTypes.parse(data)).isInstanceOfSatisfying(ApiException.class,
                    e->assertThat(e.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
        }
        var off=json.createObjectNode().put("enabled",false).put("version","2");
        assertThat(OaScheduleTypes.parse(off).time()).isNull();
        off.put("enabled",true);
        assertThatThrownBy(()->OaScheduleTypes.parse(off)).isInstanceOf(ApiException.class);
        off.put("dailyTime","00:00");
        assertThat(OaScheduleTypes.parse(off).time()).isEqualTo(LocalTime.MIDNIGHT);
        for (String version:List.of("-1","0.1","00","9999999999999999999","")) {
            off.put("version",version);
            assertThatThrownBy(()->OaScheduleTypes.parse(off)).isInstanceOf(ApiException.class);
        }
        off.put("version",1);
        assertThatThrownBy(()->OaScheduleTypes.parse(off)).isInstanceOf(ApiException.class);
    }

    @Test void fourActionsRejectNonAdminsBeforeAccessingAnyData() {
        var service=mock(OaScheduleService.class);
        var controller=new OaScheduleController(service);
        var user=new CurrentUser(7L,"viewer","测试",false);
        assertThatThrownBy(()->controller.get(user)).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->controller.save(user,json.createObjectNode())).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->controller.rounds(user,1,10)).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->controller.detail(user,1L)).isInstanceOf(ApiException.class);
        verifyNoInteractions(service);
    }

    @Test void advanceShanghaiDateWithoutRepeatingTodaysRound() {
        var utc=LocalDateTime.parse("2026-12-31T15:59:00");
        assertThat(OaScheduleTypes.next(utc,LocalTime.MIDNIGHT,false))
                .isEqualTo(LocalDateTime.parse("2026-12-31T16:00:00"));
        assertThat(OaScheduleTypes.next(utc,LocalTime.of(23,59),false))
                .isEqualTo(LocalDateTime.parse("2027-01-01T15:59:00"));
        assertThat(OaScheduleTypes.next(utc.minusHours(1),LocalTime.of(23,59),true))
                .isEqualTo(LocalDateTime.parse("2027-01-01T15:59:00"));
    }
}
