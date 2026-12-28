package com.linkpulse.tenancy.controller;

import com.linkpulse.tenancy.service.OrgContext;
import com.linkpulse.tenancy.service.TenantContext;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.UUIDSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;

import java.util.Arrays;

/** In the API docs, shows a {@link TenantContext} parameter as what clients really send: the header. */
@Component
public class TenantContextDocs implements GlobalOperationCustomizer {

    static {
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(TenantContext.class, OrgContext.class);
    }

    @Override
    public Operation customize(Operation operation, HandlerMethod endpoint) {
        boolean needsWorkspace = Arrays.asList(endpoint.getMethod().getParameterTypes()).contains(TenantContext.class);
        if (needsWorkspace) {
            operation.addParametersItem(new HeaderParameter()
                    .name(TenantContextResolver.WORKSPACE_HEADER)
                    .description("The workspace to work in; GET /api/v1/me lists yours")
                    .required(true)
                    .schema(new UUIDSchema()));
        }
        return operation;
    }
}
