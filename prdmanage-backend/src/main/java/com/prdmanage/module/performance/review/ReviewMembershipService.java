package com.prdmanage.module.performance.review;

import java.time.LocalDate;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ReviewMembershipService {
    private final ReviewMembershipMapper mapper;
    private final ReviewTypes dates;
    private final ReviewRefreshMapper refresh;
    private final ReviewSheetMapper sheets;

    public ReviewMembershipService(ReviewMembershipMapper mapper,ReviewTypes dates,ReviewRefreshMapper refresh,
                                   ReviewSheetMapper sheets) {
        this.mapper=mapper;
        this.dates=dates;
        this.refresh=refresh;
        this.sheets=sheets;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public Map<Long,String> snapshot(LocalDate month) {
        var published=mapper.roles(month);
        if (month.isBefore(dates.current()) && !refresh.rolePending(month) && mapper.exists(month))
            return published;
        var target=mapper.target(month);
        if (published.equals(target)) return published;
        sheets.protectRoles(month,target);
        mapper.synchronize(month);
        var actual=mapper.roles(month);
        if (!target.equals(actual)) throw new ReviewInputService.Changed();
        return actual;
    }

    void verify(LocalDate month,Map<Long,String> members) {
        if ((month.equals(dates.current()) || refresh.rolePending(month)) && !members.equals(mapper.target(month)))
            throw new ReviewInputService.Changed();
    }
}
