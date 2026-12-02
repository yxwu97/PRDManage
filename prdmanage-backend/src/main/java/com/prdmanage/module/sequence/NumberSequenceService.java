package com.prdmanage.module.sequence;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NumberSequenceService {

    private final NumberSequenceTransaction transaction;

    NumberSequenceService(NumberSequenceTransaction transaction) {
        this.transaction = transaction;
    }

    @Transactional(propagation = Propagation.NEVER)
    public String next(SequenceKey key) {
        var entry = transaction.allocate(key);
        return SequenceKey.format(entry.prefix(), key.digits(), entry.value());
    }

    public String nextYearlyRdProject(int year) {
        return transaction.nextYearlyRdProject(year);
    }
}
