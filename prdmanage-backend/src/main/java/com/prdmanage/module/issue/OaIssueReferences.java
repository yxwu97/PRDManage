package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.OaIssueReferenceMapper.Kind.*;
import static com.prdmanage.module.issue.OaIssueReferenceMapper.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.catalog.ProductService;
import com.prdmanage.module.integration.IntegrationProjectService;
import com.prdmanage.module.integration.OaCustomerNames;
import com.prdmanage.module.issue.OaIssueBatch.Value;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.system.UserMapper;
import com.prdmanage.module.system.UserService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class OaIssueReferences {
    private static final int MAX_OCCUPIED_NUMBERS = 100;

    public record Choice(Kind kind, String name, Candidate candidate, boolean create, boolean pending, List<Model> models) {
        public Long id() { return candidate == null ? null : candidate.id(); }
        boolean active() { return candidate != null && candidate.active(); }
    }

    public record Resolved(Long id, boolean pending) {}

    private record ArchiveKey(Kind kind, String name) {
        ArchiveKey(Choice choice) {
            this(choice.kind(), choice.name());
        }
    }

    public record Reservations(Map<ArchiveKey, String> allocated) {
        public static final Reservations EMPTY = new Reservations(Map.of());

        String number(Choice choice) {
            String number = allocated.get(new ArchiveKey(choice));
            if (number == null) throw new RetryArchive();
            return number;
        }
    }

    private final OaIssueReferenceMapper mapper;
    private final UserService users;
    private final UserMapper userMapper;
    private final IntegrationProjectService projects;
    private final ProductService products;
    private final NumberSequenceService numbers;

    OaIssueReferences(OaIssueReferenceMapper mapper, UserService users, IntegrationProjectService projects,
                      ProductService products, NumberSequenceService numbers, UserMapper userMapper) {
        this.mapper = mapper;
        this.users = users;
        this.userMapper = userMapper;
        this.projects = projects;
        this.products = products;
        this.numbers = numbers;
    }

    public Cache newCache() {
        return new Cache();
    }

    public Choice person(Cache cache, String name) {
        if (name.codePointCount(0, name.length()) > 120) return pending(PERSON, name);
        return lookup(cache, PERSON, name, false);
    }

    Choice person(Cache cache, Value<String> value) {
        return value.value() == null ? empty(PERSON, value.invalid()) : person(cache, value.value());
    }

    Choice project(Cache cache, Value<String> value) {
        return project(cache, value.value(), value.invalid());
    }

    public Choice project(Cache cache, String name, boolean invalid) {
        return name == null ? empty(PROJECT, invalid) : lookup(cache, PROJECT, name, false);
    }

    Choice hardware(Cache cache, Value<String> value) {
        return value.value() == null ? empty(HARDWARE, value.invalid()) : lookup(cache, HARDWARE, value.value(), true);
    }

    public Reservations reserve(List<Choice> choices, OaWorkflowClient.Token token) {
        var available = new EnumMap<Kind, Boolean>(Kind.class);
        var allocated = new HashMap<ArchiveKey, String>();
        for (Choice choice : choices) {
            token.check();
            if (choice.kind() == PERSON) continue;
            if (!resolveNumber(choice).create() || !available.computeIfAbsent(choice.kind(), this::canCreate)) continue;
            allocated.computeIfAbsent(new ArchiveKey(choice), key -> allocate(key.kind(), token));
        }
        return new Reservations(Map.copyOf(allocated));
    }

    private boolean canCreate(Kind kind) {
        return switch (kind) {
            case PERSON -> false;
            case PROJECT -> mapper.projectType(false) != null;
            case HARDWARE -> true;
        };
    }

    private String allocate(Kind kind, OaWorkflowClient.Token token) {
        for (int attempt = 0; attempt < MAX_OCCUPIED_NUMBERS; attempt++) {
            token.check();
            String number = numbers.next(kind.sequence);
            if (mapper.byNumber(kind, number) == null) return number;
        }
        throw new ApiException(HttpStatus.CONFLICT, "OA_ARCHIVE_NO_CONFLICT", "连续自动建档编号已被占用");
    }

    public Resolved project(CurrentUser actor, Cache cache, Long current, Choice choice, boolean apply,
                     Reservations reservations) {
        if (apply) {
            choice = resolveNumber(choice);
            if (choice.create()) {
                mapper.lockProjectCreation();
                choice = resolveNumber(lookup(cache, PROJECT, choice.name(), false));
            }
        }
        var ids = new TreeSet<Long>();
        if (current != null) ids.add(current);
        if (apply && choice.id() != null) ids.add(choice.id());
        var locked = mapper.byIds(PROJECT, List.copyOf(ids), true);
        if (apply) cache.verifyProjectStamp();
        if (!apply || !choice.create()) {
            if (apply) verify(choice, locked);
            return new Resolved(apply && choice.id() != null ? choice.id() : current, choice.pending());
        }
        Long type = mapper.projectType(true);
        if (type == null) return new Resolved(current, true);
        String name = choice.name();
        String number = reservations.number(choice);
        return new Resolved(create(cache, choice, () ->
                projects.createFromOa(actor, number, name, type)), false);
    }

    Resolved hardware(CurrentUser actor, Cache cache, Choice desired, Reservations reservations) {
        var choice = resolveNumber(desired);
        if (choice.create()) {
            String number = reservations.number(choice);
            return new Resolved(create(cache, choice, () ->
                    products.createFromOa(actor, number, choice.name())), false);
        }
        if (choice.id() != null) {
            verify(choice, mapper.byIds(HARDWARE, List.of(choice.id()), true));
            if (!choice.models().equals(mapper.modelsByIds(choice.models().stream().map(Model::id).toList(), true))) {
                throw IssueChecks.versionConflict();
            }
        }
        return new Resolved(choice.id(), choice.pending());
    }

    public People people(CurrentUser actor, Cache cache, List<Choice> choices) {
        var ids = choices.stream().map(Choice::id).filter(Objects::nonNull).distinct().sorted().toList();
        var locked = mapper.byIds(PERSON, ids, true);
        choices.forEach(choice -> verify(choice, locked));
        return new People(actor, cache);
    }

    boolean hasActivePeople(List<Long> ids) {
        return mapper.byIds(PERSON, ids, true).stream().anyMatch(Candidate::active);
    }

    public class People {
        private final CurrentUser actor;
        private final Cache cache;
        private final Map<String, Long> created = new HashMap<>();

        People(CurrentUser actor, Cache cache) {
            this.actor = actor;
            this.cache = cache;
        }

        public Resolved resolve(Choice desired) {
            if (!desired.create()) return new Resolved(desired.id(), desired.pending());
            Long alreadyCreated = created.get(desired.name());
            if (alreadyCreated != null) return new Resolved(alreadyCreated, false);
            userMapper.lockLoginNumberAllocation();
            var candidates = new LinkedHashMap<Long, Candidate>();
            for (var row : mapper.all(PERSON)) {
                if (OaIssueBatch.normalizedName(row.name()).equals(desired.name())) {
                    candidates.put(row.id(), row);
                }
            }
            var choice = candidates.isEmpty() ? resolveNumber(desired)
                    : select(PERSON, desired.name(), candidates, List.of());
            if (!choice.create()) {
                if (choice.id() != null) verify(choice, mapper.byIds(PERSON, List.of(choice.id()), true));
                return new Resolved(choice.id(), choice.pending());
            }
            Long department = mapper.rootDepartment();
            if (department == null) return new Resolved(null, true);
            long id = create(cache, choice, () -> users.createFromOa(actor, choice.name(), department));
            created.put(choice.name(), id);
            return new Resolved(id, false);
        }
    }

    private Choice lookup(Cache cache, Kind kind, String name, boolean withModels) {
        var candidates = cache.names(kind, name);
        List<Model> models = withModels ? matchingModels(cache, name) : List.of();
        if (withModels) addHardwareMatches(candidates, name, models);
        if (!candidates.isEmpty()) return select(kind, name, candidates, models);
        return new Choice(kind, name, null, true, false, List.of());
    }

    private Choice resolveNumber(Choice choice) {
        if (!choice.create()) return choice;
        String name = choice.name();
        var kind = choice.kind();
        var deterministic = mapper.byCurrentOrLegacyNumber(kind, legacyNumber(kind, name));
        if (deterministic == null) return choice;
        if (!OaIssueBatch.normalizedName(deterministic.name()).equals(name)) {
            throw new ApiException(HttpStatus.CONFLICT, "OA_ARCHIVE_NO_CONFLICT", "自动建档编号已被其他档案占用");
        }
        return select(kind, name, Map.of(deterministic.id(), deterministic), List.of());
    }

    private List<Model> matchingModels(Cache cache, String name) {
        var ids = new LinkedHashMap<Long, Model>();
        var baseline = cache.models().getOrDefault(name, List.of()).stream().map(Model::id).toList();
        mapper.modelsByIds(baseline, false).forEach(m -> ids.put(m.id(), m));
        mapper.models(name).forEach(m -> ids.put(m.id(), m));
        return ids.values().stream().filter(m -> OaIssueBatch.normalizedName(m.modelNo()).equals(name))
                .sorted(java.util.Comparator.comparingLong(Model::id)).toList();
    }

    private void addHardwareMatches(Map<Long, Candidate> candidates, String name, List<Model> models) {
        var hardware = mapper.byCurrentOrLegacyNumber(HARDWARE, name.toUpperCase(Locale.ROOT));
        if (hardware != null) candidates.put(hardware.id(), hardware);
        var linked = models.stream().map(Model::productId).distinct().sorted().toList();
        for (var candidate : mapper.byIds(HARDWARE, linked, false)) candidates.put(candidate.id(), candidate);
    }

    private Choice select(Kind kind, String name, Map<Long, Candidate> candidates, List<Model> models) {
        if (candidates.size() != 1) return pending(kind, name);
        var candidate = candidates.values().iterator().next();
        return candidate.usable() ? new Choice(kind, name, candidate, false, false, models) : pending(kind, name);
    }

    private static Choice empty(Kind kind, boolean pending) {
        return new Choice(kind, null, null, false, pending, List.of());
    }

    private static Choice pending(Kind kind, String name) {
        return new Choice(kind, name, null, false, true, List.of());
    }

    private static void verify(Choice choice, List<Candidate> locked) {
        if (choice.candidate() != null && !locked.contains(choice.candidate())) {
            throw IssueChecks.versionConflict();
        }
    }

    private long create(Cache cache, Choice choice, LongSupplier insert) {
        try {
            long id = insert.getAsLong();
            Candidate record = mapper.byIds(choice.kind(), List.of(id), false).getFirst();
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { cache.remember(choice.kind(), record); }
            });
            return id;
        } catch (DuplicateKeyException conflict) {
            throw new RetryArchive(conflict);
        }
    }

    private static String legacyNumber(Kind kind, String name) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(name.getBytes(StandardCharsets.UTF_8));
            return kind.legacyPrefix + HexFormat.of().withUpperCase().formatHex(bytes)
                    .substring(0, 64 - kind.legacyPrefix.length());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static class RetryArchive extends RuntimeException {
        RetryArchive() { super("OA 自动建档编号需重新预留"); }
        RetryArchive(DuplicateKeyException cause) { super(cause); }
    }

    public class Cache {
        private final Map<Kind, Map<String, List<Candidate>>> indexes = new EnumMap<>(Kind.class);
        private ProjectStamp projectStamp;
        private Map<String, Map<Long, Candidate>> projectNames;
        private Map<String, Map<Long, Candidate>> projectAliases;
        private Map<String, List<Model>> models;

        Map<Long, Candidate> names(Kind kind, String name) {
            if (kind == PROJECT) return projectCandidates(name);
            var baseline = index(kind).getOrDefault(name, List.of());
            var candidates = new LinkedHashMap<Long, Candidate>();
            var current = mapper.byIds(kind, baseline.stream().map(Candidate::id).toList(), false);
            current.forEach(row -> add(candidates, row, name));
            mapper.exact(kind, name).forEach(row -> add(candidates, row, name));
            return candidates;
        }

        private Map<Long, Candidate> projectCandidates(String name) {
            var stamp = mapper.projectStamp();
            if (!stamp.equals(projectStamp)) loadProjects(stamp);
            return projectNames.getOrDefault(name, projectAliases.getOrDefault(name, Map.of()));
        }

        private void loadProjects(ProjectStamp stamp) {
            var rows = mapper.all(PROJECT);
            if (!stamp.equals(mapper.projectStamp())) throw IssueChecks.versionConflict();
            projectNames = new HashMap<>();
            projectAliases = new HashMap<>();
            for (Candidate row : rows) {
                indexProject(projectNames, row.name(), row);
                for (String alias : OaCustomerNames.split(row.oaCustomerNames())) {
                    indexProject(projectAliases, alias, row);
                }
            }
            projectStamp = stamp;
        }

        private void indexProject(Map<String, Map<Long, Candidate>> index, String name, Candidate row) {
            index.computeIfAbsent(OaIssueBatch.normalizedName(name), key -> new LinkedHashMap<>()).put(row.id(), row);
        }

        private void verifyProjectStamp() {
            if (!Objects.equals(projectStamp, mapper.projectStamp())) throw IssueChecks.versionConflict();
        }

        Map<String, List<Model>> models() {
            if (models == null) {
                models = mapper.models().stream().collect(Collectors.groupingBy(
                        model -> OaIssueBatch.normalizedName(model.modelNo())));
            }
            return models;
        }

        public void invalidate() {
            indexes.clear();
            projectStamp = null;
            models = null;
        }

        private Map<String, List<Candidate>> index(Kind kind) {
            return indexes.computeIfAbsent(kind, key -> mapper.all(key).stream().collect(Collectors.groupingBy(
                    row -> OaIssueBatch.normalizedName(row.name()))));
        }

        private void remember(Kind kind, Candidate record) {
            if (kind == PROJECT) {
                projectStamp = null;
                return;
            }
            var index = indexes.get(kind);
            if (index == null) return;
            index.computeIfAbsent(OaIssueBatch.normalizedName(record.name()), name -> new ArrayList<>()).add(record);
        }

        private void add(Map<Long, Candidate> target, Candidate row, String name) {
            if (OaIssueBatch.normalizedName(row.name()).equals(name)) target.put(row.id(), row);
        }
    }
}
