package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationMergeTypes.*;
import static com.prdmanage.module.integration.IntegrationProjectMapper.ProjectState;
import static com.prdmanage.module.integration.IntegrationProjectMergeMapper.*;
import static com.prdmanage.module.integration.IntegrationTypes.ProjectStatus;
import static com.prdmanage.module.integration.IntegrationTypes.ProjectType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.system.OperationAudit;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class IntegrationProjectMergeService {
    private static final TargetType TYPE = TargetType.INTEGRATION_PROJECT;
    private final IntegrationProjectMapper projects;
    private final IntegrationProjectMergeMapper merges;
    private final ObjectAccessService access;
    private final BusinessClock clock;
    private final OperationAudit audit;
    private final ObjectMapper json;

    IntegrationProjectMergeService(IntegrationProjectMapper projects, IntegrationProjectMergeMapper merges,
                                   ObjectAccessService access, BusinessClock clock, OperationAudit audit, ObjectMapper json) {
        this.projects = projects;
        this.merges = merges;
        this.access = access;
        this.clock = clock;
        this.audit = audit;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public List<MergeCandidate> preview(CurrentUser actor, List<String> rawIds) {
        var unique = new LinkedHashSet<Long>();
        if (rawIds != null) {
            for (String rawId : rawIds) unique.add(parseId(rawId));
        }
        var ids = List.copyOf(unique);
        checkSize(ids.size(), "ids");
        requireReadable(actor, ids);
        var indexed = merges.preview(ids).stream().collect(Collectors.toMap(MergeCandidate::id, Function.identity()));
        var candidates = ids.stream().map(indexed::get).toList();
        for (var candidate : candidates) {
            if (candidate == null) throw IntegrationChecks.missing();
            requireActive(candidate.archived());
        }
        OaCustomerNames.merge(candidates.stream().map(MergeCandidate::name).toList(),
                candidates.stream().map(MergeCandidate::oaCustomerNames).toList());
        return candidates;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectMergeResult merge(CurrentUser actor, ProjectMergeRequest input) {
        var versions = versions(input);
        requireReadable(actor, List.copyOf(versions.keySet()));
        var locked = lockProjects(versions);
        var target = locked.get(input.targetProjectId());
        var sources = locked.values().stream().filter(project -> project.id() != target.id()).toList();
        var ordered = versions.keySet().stream().map(locked::get).toList();
        var aliases = OaCustomerNames.merge(ordered.stream().map(ProjectState::name).toList(),
                ordered.stream().map(ProjectState::oaCustomerNames).toList());

        var move = new Move(target.id(), sources.stream().map(ProjectState::id).toList(), clock.utcDateTime());
        if (merges.lockOaDependencies(move.sources())) throw IntegrationChecks.dependency();
        var migrated = migrate(move, target.acceptedOn(), sources);
        merges.finish(move, aliases);
        recordAudit(actor, target, sources, aliases, migrated);
        var project = projects.find(target.id()).orElseThrow(IntegrationChecks::missing);
        return new ProjectMergeResult(project, sources.size(), migrated.issues().size(), migrated.devices().size(),
                migrated.tasks().size(), migrated.documents().size(), migrated.contacts().size(), migrated.presalesSupports().size());
    }

    private Migrated migrate(Move move, LocalDate acceptedOn, List<ProjectState> sources) {
        var issues = merges.moveIssues(move);
        var presales = merges.movePresalesSupports(move);
        var tasks = migrateTasks(move, sources);
        var devices = migrateDevices(move, acceptedOn);
        var contacts = merges.moveContacts(move);
        var documents = merges.moveDocuments(move);
        var comments = merges.moveComments(move);
        return new Migrated(issues, tasks, devices, contacts, documents, comments, presales);
    }

    private void requireReadable(CurrentUser actor, List<Long> ids) {
        for (long id : ids) access.requireReadable(actor, new ObjectKey(TYPE, id));
    }

    private Map<Long, ProjectState> lockProjects(Map<Long, Long> versions) {
        var locked = new LinkedHashMap<Long, ProjectState>();
        for (long id : versions.keySet().stream().sorted().toList()) {
            var project = projects.state(id, " FOR UPDATE").orElseThrow(IntegrationChecks::missing);
            requireActive(project.archived());
            IntegrationChecks.version(project.version(), versions.get(id));
            locked.put(id, project);
        }
        return locked;
    }

    private List<TaskMove> migrateTasks(Move move, List<ProjectState> sources) {
        var projectNumbers = sources.stream().collect(Collectors.toMap(ProjectState::id, ProjectState::projectNo));
        var projects = new ArrayList<>(move.sources());
        projects.add(move.target());
        var tasks = merges.lockTasks(projects);
        var originalNumbers = tasks.stream().map(Task::taskNo).map(this::numberKey).collect(Collectors.toSet());
        var used = new HashSet<String>();
        for (var task : tasks) {
            if (task.projectId() == move.target()) used.add(numberKey(task.taskNo()));
        }
        var moved = new ArrayList<TaskMove>();
        for (var task : tasks) {
            if (task.projectId() == move.target()) continue;
            String number = task.taskNo();
            if (!used.add(numberKey(number))) {
                number = uniqueTaskNumber(number, projectNumbers.get(task.projectId()), originalNumbers, used);
            }
            merges.moveTask(move, task.id(), number);
            moved.add(new TaskMove(task.id(), task.taskNo(), number));
        }
        return moved;
    }

    private String uniqueTaskNumber(String taskNo, String projectNo, Set<String> reserved, Set<String> used) {
        for (int attempt = 1; ; attempt++) {
            String serial = attempt == 1 ? "" : "~" + attempt;
            String suffix = "~" + prefix(projectNo, 62 - serial.length()) + serial;
            String candidate = prefix(taskNo, 64 - suffix.codePointCount(0, suffix.length())) + suffix;
            String key = numberKey(candidate);
            if (!reserved.contains(key) && used.add(key)) return candidate;
        }
    }

    private String numberKey(String number) {
        int end = number.length();
        while (end > 0 && number.charAt(end - 1) == ' ') end--;
        return number.substring(0, end);
    }

    private static String prefix(String value, int length) {
        return value.substring(0, value.offsetByCodePoints(0, Math.min(length, value.codePointCount(0, value.length()))));
    }

    private List<DeviceMove> migrateDevices(Move move, LocalDate acceptedOn) {
        var moved = new ArrayList<DeviceMove>();
        for (var device : merges.lockDevices(move.sources())) {
            var expiry = WarrantyDates.expiresOn(acceptedOn, device.warrantyDuration(), device.warrantyUnit());
            merges.moveDevice(move, device.id(), expiry);
            moved.add(new DeviceMove(device.id(), device.warrantyExpiresOn(), expiry));
        }
        return moved;
    }

    private void recordAudit(CurrentUser actor, ProjectState target, List<ProjectState> sources, String aliases,
                             Migrated migrated) {
        var summary = json.createObjectNode();
        summary.putObject("oaCustomerNames").put("before", target.oaCustomerNames()).put("after", aliases);
        var merged = summary.putArray("mergedProjects");
        for (var source : sources) {
            var snapshot = snapshot(source);
            merged.add(snapshot);
            var deletion = json.createObjectNode().put("targetProjectId", Long.toString(target.id()))
                    .put("targetProjectNo", target.projectNo());
            deletion.set("project", snapshot);
            audit.record(actor.id(), TYPE.name(), source.id(), "MERGE_DELETE", deletion);
        }
        summary.set("issues", json.valueToTree(new MovedIds(migrated.issues())));
        summary.set("presalesSupports", json.valueToTree(new MovedIds(migrated.presalesSupports())));
        summary.set("tasks", json.valueToTree(new MovedIds(migrated.tasks().stream().map(TaskMove::id).toList())));
        summary.set("devices", json.valueToTree(new MovedIds(migrated.devices().stream().map(DeviceMove::id).toList())));
        summary.set("documents", json.valueToTree(new MovedIds(migrated.documents())));
        summary.set("contacts", json.valueToTree(new MovedIds(migrated.contacts())));
        summary.set("comments", json.valueToTree(new MovedIds(migrated.comments())));
        summary.set("taskRenames", json.valueToTree(migrated.tasks().stream()
                .filter(task -> !task.before().equals(task.after())).toList()));
        summary.set("deviceWarrantyChanges", json.valueToTree(migrated.devices()));
        audit.record(actor.id(), TYPE.name(), target.id(), "MERGE", summary);
    }

    private JsonNode snapshot(ProjectState project) {
        return json.valueToTree(new ProjectSnapshot(project.id(), project.projectNo(), project.name(),
                project.oaCustomerNames(), project.customerTypeItemId(), project.projectType(), project.partnerName(),
                project.province(), project.city(), project.managerId(), project.status(), project.acceptedOn()));
    }

    private static Map<Long, Long> versions(ProjectMergeRequest input) {
        checkSize(input.items().size(), "items");
        var versions = new LinkedHashMap<Long, Long>();
        for (var item : input.items()) {
            if (versions.putIfAbsent(item.id(), item.version()) != null) {
                throw IntegrationChecks.field("items", "参与合并的项目不能重复");
            }
        }
        if (!versions.containsKey(input.targetProjectId())) {
            throw IntegrationChecks.field("targetProjectId", "主项目须从参与合并的项目中选择");
        }
        return versions;
    }

    private static long parseId(String raw) {
        if (raw != null && raw.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(raw);
            } catch (NumberFormatException ignored) {
                // Handle out-of-range decimal IDs as field validation errors.
            }
        }
        throw IntegrationChecks.field("ids", "项目 ID 必须为有效的十进制正整数");
    }

    private static void checkSize(int size, String field) {
        if (size < 2 || size > 50) throw IntegrationChecks.field(field, "请选择 2 至 50 个未归档集成项目");
    }

    private static void requireActive(boolean archived) {
        if (archived) throw IntegrationChecks.archived();
    }

    private record TaskMove(long id, String before, String after) {}
    private record DeviceMove(long id, LocalDate before, LocalDate after) {}
    private record MovedIds(List<Long> ids, int count) {
        MovedIds(List<Long> ids) { this(ids, ids.size()); }
    }
    private record Migrated(List<Long> issues, List<TaskMove> tasks, List<DeviceMove> devices, List<Long> contacts,
                            List<Long> documents, List<Long> comments, List<Long> presalesSupports) {}
    private record ProjectSnapshot(long id, String projectNo, String name, String oaCustomerNames,
                                   long customerTypeItemId, ProjectType projectType, String partnerName,
                                   String province, String city, Long managerId, ProjectStatus status,
                                   LocalDate acceptedOn) {}
}
