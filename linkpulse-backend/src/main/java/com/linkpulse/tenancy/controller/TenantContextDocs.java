package com.linkpulse.tenancy.controller;

import com.linkpulse.tenancy.service.OrgContext;
import com.linkpulse.tenancy.service.TenantContext;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.UUIDSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.PathParameter;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.method.HandlerMethod;

import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * In the API docs, shows a {@link TenantContext} parameter as what clients really send: the
 * workspace's id in the path or, for endpoints without one, in the header.
 */
@Component
public class TenantContextDocs implements GlobalOperationCustomizer {

    static {
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(TenantContext.class, OrgContext.class);
    }

    @Override
    public Operation customize(Operation operation, HandlerMethod endpoint) {
        boolean needsWorkspace = Arrays.asList(endpoint.getMethod().getParameterTypes()).contains(TenantContext.class);
        if (needsWorkspace) {
            Parameter workspace = isInPath(endpoint)
                    ? new PathParameter().name(TenantContextResolver.WORKSPACE_IN_PATH)
                    : new HeaderParameter().name(TenantContextResolver.WORKSPACE_HEADER);
            operation.addParametersItem(workspace
                    .description("The workspace to work in; GET /api/v1/me lists yours")
                    .required(true)
                    .schema(new UUIDSchema()));
        }
        return operation;
    }

    private static boolean isInPath(HandlerMethod endpoint) {
        return Stream.of(endpoint.getBeanType(), endpoint.getMethod())
                .map(element -> AnnotatedElementUtils.findMergedAnnotation(element, RequestMapping.class))
                .filter(Objects::nonNull)
                .flatMap(mapping -> Arrays.stream(mapping.path()))
                .anyMatch(path -> path.contains("{" + TenantContextResolver.WORKSPACE_IN_PATH + "}"));
    }
}
