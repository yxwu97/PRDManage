package com.prdmanage.module.access;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ObjectAccessService {

    private final ObjectProvider<ObjectAccessAdapter> adapters;
    private final ObjectProvider<CollaborationDependencyProbe> dependencies;
    private final ObjectScopePolicy policy;

    public ObjectAccessService(ObjectProvider<ObjectAccessAdapter> adapters,
                               ObjectProvider<CollaborationDependencyProbe> dependencies,
                               ObjectScopePolicy policy) {
        this.adapters = adapters;
        this.dependencies = dependencies;
        this.policy = policy;
    }

    public ObjectAccessAdapter.Target requireReadable(CurrentUser actor, ObjectKey target) {
        return resolve(actor, target, ObjectAccessAdapter.Lock.NONE);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public ObjectAccessAdapter.Target lockWritable(CurrentUser actor, ObjectKey target) {
        var object = resolve(actor, target, ObjectAccessAdapter.Lock.SHARE);
        if (object.archived()) {
            throw new ApiException(HttpStatus.CONFLICT, "OBJECT_ARCHIVED", "归档对象只读");
        }
        return object;
    }

    public List<Long> preferredUserIds(CurrentUser actor, ObjectKey target) {
        requireReadable(actor, target);
        return adapter(target.targetType()).preferredUserIds(target.targetId()).stream().distinct().toList();
    }

    public ObjectScopePolicy.SqlScope scope(CurrentUser actor, TargetType type, String tableAlias) {
        return policy.scope(actor, type, tableAlias);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireNoCollaborationDependency(ObjectKey target) {
        if (dependencies.stream().anyMatch(probe -> probe.hasDependency(target))) {
            throw new ApiException(HttpStatus.CONFLICT, "DEPENDENCY_EXISTS", "对象已有协作记录");
        }
    }

    private ObjectAccessAdapter.Target resolve(CurrentUser actor, ObjectKey target, ObjectAccessAdapter.Lock lock) {
        if (!policy.mayRead(actor, target)) {
            throw notFound();
        }
        return adapter(target.targetType()).find(target.targetId(), lock).orElseThrow(ObjectAccessService::notFound);
    }

    private ObjectAccessAdapter adapter(TargetType type) {
        Map<TargetType, ObjectAccessAdapter> registry = adapters.stream()
                .collect(Collectors.toUnmodifiableMap(ObjectAccessAdapter::targetType, Function.identity()));
        var adapter = registry.get(type);
        if (adapter == null) {
            throw notFound();
        }
        return adapter;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "对象不可访问");
    }
}
