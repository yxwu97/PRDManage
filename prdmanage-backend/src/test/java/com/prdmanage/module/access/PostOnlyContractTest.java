package com.prdmanage.module.access;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class PostOnlyContractTest {
    static class Routes extends RequestMappingHandlerMapping {
        void load() throws Exception {
            var scan = new ClassPathScanningCandidateComponentProvider(false);
            scan.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
            for (var type : scan.findCandidateComponents("com.prdmanage.module")) {
                var controller = Class.forName(type.getBeanClassName());
                Object bean = mock(controller);
                for (var method : controller.getDeclaredMethods()) {
                    var info = getMappingForMethod(method, controller);
                    if (info != null) registerMapping(info, bean, method);
                }
            }
        }
        HandlerMethod resolve(String method, String path) throws Exception {
            var request = new MockHttpServletRequest(method,path);
            request.setContentType("application/json");
            ServletRequestPathUtils.parseAndCache(request);
            return (HandlerMethod) Objects.requireNonNull(getHandler(request),path).getHandler();
        }
    }
    @Test void allReplacementsAndExistingActions() throws Exception {
        var routes = new Routes();
        routes.load();
        var rows = new BufferedReader(new InputStreamReader(
            Objects.requireNonNull(getClass().getResourceAsStream("/post-only-routes.tsv")),
            StandardCharsets.UTF_8)).lines().toList();
        assertEquals(40,rows.size());
        for (String row : rows) {
            String[] pair = row.split("\t");
            var resources = java.util.regex.Pattern.compile("\\{resource:([^}]+)}").matcher(pair[1]);
            for (String resource : resources.find() ? resources.group(1).split("\\|") : new String[]{""}) {
                String path = pair[1].replaceAll("\\{resource:[^}]+}",resource)
                    .replace("{month}","2026-12").replace("{moduleCode}","ISSUE").replaceAll("\\{[^}]+}","12");
                assertThrows(HttpRequestMethodNotSupportedException.class,()->routes.resolve("PUT",path),path);
                HandlerMethod handler = routes.resolve("POST",path);
                assertEquals(pair[0]+"Controller",handler.getMethod().getDeclaringClass().getSimpleName(),path);
                assertTrue(Arrays.stream(handler.getMethod().getAnnotations())
                    .anyMatch(a->a.annotationType().getSimpleName().equals("UpdateAction")),path);
            }
        }
        for (var resource : List.of("rd-projects","tasks","issues","device-models","roles","integration-projects","presales-supports")) {
            assertEquals("ExportController",routes.resolve("POST","/api/"+resource+"/exports")
                .getMethod().getDeclaringClass().getSimpleName(), resource);
        }
        for (String action : List.of("tasks/batch-delete","tasks/historical-dates","issues/historical-status",
            "issues/historical-dates","issues/batch-status","presales-supports/batch-status","presales-supports/historical-status",
            "technical-support/operations/exports","technical-support/operations/batch-status","integration-projects/merge")) {
            assertFalse(routes.resolve("POST","/api/"+action).getMethod().getName().equals("update"),action);
        }
        assertTrue(routes.getHandlerMethods().keySet().stream()
            .noneMatch(r->r.getMethodsCondition().getMethods().contains(RequestMethod.PUT)));
    }
}
