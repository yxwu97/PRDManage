package com.prdmanage.module.system;

import static com.prdmanage.module.access.TargetType.ISSUE;
import static com.prdmanage.module.access.TargetType.PRESALES_SUPPORT;
import static com.prdmanage.module.access.TargetType.RD_PROJECT;
import static com.prdmanage.module.access.TargetType.RD_TASK;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.system.SystemDtos.PersonProfile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class PersonProfileService {

    private final BusinessClock clock;
    private final ObjectAccessService access;
    private final PersonProfileMapper mapper;
    private final int superOverdueDays;

    PersonProfileService(BusinessClock clock, ObjectAccessService access, PersonProfileMapper mapper,
                         @Value("${prdmanage.cockpit.issue-super-overdue-days}") int superOverdueDays) {
        this.clock = clock;
        this.access = access;
        this.mapper = mapper;
        this.superOverdueDays = superOverdueDays;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PersonProfile profile(CurrentUser actor, long id) {
        var person = mapper.person(id);
        var today = clock.businessDate();
        var dates = new PersonProfileMapper.Dates(today, today.withDayOfMonth(1), today.withDayOfYear(1), superOverdueDays);
        return new PersonProfile(id, person.userNo(), person.displayName(), person.departmentName(), person.jobTitle(),
                person.phone(), person.email(), person.status(), today, dates.monthStart(), dates.yearStart(),
                superOverdueDays, mapper.issues(id, dates, access.scope(actor, ISSUE, "i")),
                mapper.presales(id, dates, access.scope(actor, PRESALES_SUPPORT, "s")),
                mapper.rdTasks(id, dates, access.scope(actor, RD_TASK, "t"), access.scope(actor, RD_PROJECT, "p")));
    }
}
