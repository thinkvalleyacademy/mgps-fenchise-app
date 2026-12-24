package com.mgps.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.tenant.TenantContext;
import com.mgps.user.security.AuthenticatedUser;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The MCP server: the school's read-only tools at {@code /api/mcp} over Streamable HTTP.
 *
 * <p>It is an ordinary servlet behind the app's own filters, so a call carries the person's
 * normal sign-in token: the security filter authenticates it and the tenant filter points it
 * at their branch's database, exactly as for a screen. Tools run on that same request thread
 * ({@code immediateExecution}); the caller is also copied into the MCP transport context and
 * put back if a tool ever runs on another thread, so no tool can run as "nobody".
 *
 * <p>Clients only see the tools the caller's role may use ({@code tools/list} is filtered),
 * and every call checks the role again before running.
 */
@Configuration
@ConditionalOnProperty(name = "app.mcp.enabled", havingValue = "true", matchIfMissing = true)
public class McpServerConfig {

    private static final Logger log = LoggerFactory.getLogger(McpServerConfig.class);
    static final String AUTH = "mgps.auth";
    static final String TENANT = "mgps.tenant";

    private static final String INSTRUCTIONS = """
        Read-only tools for a school franchise (Think Valley Academy Franchise Console): attendance, fees, \
        admissions and enquiries, the school calendar, and for head office every branch. \
        Every answer must come from a tool. Amounts are Indian rupees. \
        Branch staff are always answered about their own branch; head-office users pass a schoolId from list_branches.""";

    @Bean
    public HttpServletStreamableServerTransportProvider mcpTransport(ObjectMapper objectMapper) {
        return HttpServletStreamableServerTransportProvider.builder()
            .jsonMapper(mapper(objectMapper))
            .mcpEndpoint("/mcp")
            .keepAliveInterval(Duration.ofSeconds(25))
            // Copy the signed-in person and their branch out of the request, for the tool call.
            .contextExtractor(request -> {
                Map<String, Object> ctx = new HashMap<>();
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                if (auth != null) ctx.put(AUTH, auth);
                if (TenantContext.isSet()) ctx.put(TENANT, TenantContext.getTenant());
                return McpTransportContext.create(ctx);
            })
            .build();
    }

    @Bean
    public ServletRegistrationBean<HttpServletStreamableServerTransportProvider> mcpServlet(HttpServletStreamableServerTransportProvider transport) {
        ServletRegistrationBean<HttpServletStreamableServerTransportProvider> bean = new ServletRegistrationBean<>(transport, "/mcp");
        bean.setName("mcp");
        bean.setAsyncSupported(true);
        bean.setLoadOnStartup(1);
        return bean;
    }

    @Bean(destroyMethod = "closeGracefully")
    public McpSyncServer mcpServer(HttpServletStreamableServerTransportProvider transport, SchoolTools tools, SchoolPrompts prompts,
                                   ObjectMapper objectMapper) {
        McpJsonMapper json = mapper(objectMapper);
        List<McpServerFeatures.SyncToolSpecification> specs = tools.all().stream().map(t -> spec(t, tools, json)).toList();
        List<McpServerFeatures.SyncPromptSpecification> promptSpecs = prompts.all().stream().map(McpServerConfig::promptSpec).toList();
        return McpServer.sync(transport)
            .serverInfo("franchise-console", "1.0.0")
            .instructions(INSTRUCTIONS)
            .capabilities(McpSchema.ServerCapabilities.builder().tools(false).prompts(false).build())
            .jsonMapper(json)
            // Run tools on the request thread, where the sign-in and branch already are.
            .immediateExecution(true)
            // Long enough for a person to answer a branch picker (elicitation).
            .requestTimeout(Duration.ofSeconds(120))
            // tools/list shows each person only the tools their role may use.
            .addToolFilter((ctx, tool) -> tools.all().stream()
                .filter(t -> t.name().equals(tool.name())).findFirst()
                .map(t -> t.allowedFor(user(ctx))).orElse(false))
            .tools(specs)
            .prompts(promptSpecs)
            .build();
    }

    private static McpJsonMapper mapper(ObjectMapper objectMapper) {
        return new JacksonMcpJsonMapper(objectMapper.copy());
    }

    /** A prompt any client can list; filling it in checks the role, since prompts/list has no per-person filter. */
    private static McpServerFeatures.SyncPromptSpecification promptSpec(SchoolPrompts.Prompt p) {
        McpSchema.Prompt definition = new McpSchema.Prompt(p.name(), p.title(), p.description(),
            p.args().stream().map(a -> new McpSchema.PromptArgument(a.name(), a.description(), a.required())).toList());
        return new McpServerFeatures.SyncPromptSpecification(definition, (exchange, request) -> {
            AuthenticatedUser user = user(exchange.transportContext());
            if (!p.allowedFor(user)) {
                return new McpSchema.GetPromptResult("Not for your role", List.of(new McpSchema.PromptMessage(McpSchema.Role.USER,
                    new McpSchema.TextContent("This prompt is not available for your role. Ask your own question instead."))));
            }
            Map<String, String> values = new HashMap<>();
            if (request.arguments() != null) request.arguments().forEach((k, v) -> values.put(k, v == null ? null : String.valueOf(v)));
            return new McpSchema.GetPromptResult(p.description(),
                List.of(new McpSchema.PromptMessage(McpSchema.Role.USER, new McpSchema.TextContent(p.render(values)))));
        });
    }

    private static McpServerFeatures.SyncToolSpecification spec(SchoolTools.Tool tool, SchoolTools tools, McpJsonMapper json) {
        McpSchema.Tool definition = McpSchema.Tool.builder()
            .name(tool.name())
            .title(tool.title())
            .description(tool.description())
            .inputSchema(tool.inputSchema())
            // Hints for clients: reads only, safe to repeat, never reaches outside the school's data.
            .annotations(new McpSchema.ToolAnnotations(tool.title(), true, false, true, false, null))
            .build();
        return McpServerFeatures.SyncToolSpecification.builder()
            .tool(definition)
            .callHandler((exchange, request) -> call(tool, exchange.transportContext(), request.arguments(), json,
                (user, ex) -> askForBranch(exchange, tools, user)))
            .build();
    }

    /** Runs one tool as the signed-in person; failures come back as tool errors the model can read. */
    /** Asks the person to pick a branch (MCP elicitation); null when the client can't ask or they declined. */
    @FunctionalInterface
    interface BranchAsker {
        String ask(AuthenticatedUser user, SchoolTools.BranchNeeded why);
    }

    static McpSchema.CallToolResult call(SchoolTools.Tool tool, McpTransportContext ctx, Map<String, Object> args, McpJsonMapper json) {
        return call(tool, ctx, args, json, null);
    }

    static McpSchema.CallToolResult call(SchoolTools.Tool tool, McpTransportContext ctx, Map<String, Object> args, McpJsonMapper json,
                                         BranchAsker branchAsker) {
        long started = System.currentTimeMillis();
        SecurityContext previousSecurity = SecurityContextHolder.getContext();
        String previousTenant = TenantContext.isSet() ? TenantContext.getTenant() : null;
        boolean restored = false;
        try {
            // Safety net: if this ever runs off the request thread, carry the caller over.
            if (SecurityContextHolder.getContext().getAuthentication() == null && ctx != null && ctx.get(AUTH) instanceof Authentication a) {
                SecurityContext sc = SecurityContextHolder.createEmptyContext();
                sc.setAuthentication(a);
                SecurityContextHolder.setContext(sc);
                if (ctx.get(TENANT) instanceof String tenant) TenantContext.setTenant(tenant);
                restored = true;
            }
            AuthenticatedUser user = user(ctx);
            if (user == null) {
                return error("Sign in first.");
            }
            if (!tool.allowedFor(user)) {
                log.info("MCP tool {} refused for user {}", tool.name(), user.getUserId());
                return error("You don't have access to " + tool.title().toLowerCase() + ".");
            }
            Map<String, Object> input = args == null ? Map.of() : args;
            Object result;
            try {
                result = tool.handler().apply(user, input);
            } catch (SchoolTools.BranchNeeded why) {
                String picked = branchAsker == null ? null : branchAsker.ask(user, why);
                if (picked == null) throw why;
                Map<String, Object> withBranch = new HashMap<>(input);
                withBranch.put("schoolId", picked);
                result = tool.handler().apply(user, withBranch);
            }
            log.info("MCP tool {} by user {} in {} ms", tool.name(), user.getUserId(), System.currentTimeMillis() - started);
            return McpSchema.CallToolResult.builder()
                .structuredContent(result)
                .addTextContent(json.writeValueAsString(result))
                .build();
        } catch (AccessDeniedException | BusinessLogicException | ResourceNotFoundException e) {
            return error(e.getMessage());
        } catch (Exception e) {
            log.warn("MCP tool {} failed: {}", tool.name(), e.toString());
            return error("Something went wrong reading that. Try again, or ask in a simpler way.");
        } finally {
            if (restored) {
                SecurityContextHolder.setContext(previousSecurity);
                if (previousTenant != null) TenantContext.setTenant(previousTenant); else TenantContext.clear();
            }
        }
    }

    /**
     * Elicitation: the server asks the client to show the person a form (here one branch picker) and
     * waits for the answer. Only for clients that said they support it; the ADK agent doesn't, so it
     * gets the plain message and calls list_branches itself.
     */
    static String askForBranch(io.modelcontextprotocol.server.McpSyncServerExchange exchange, SchoolTools tools, AuthenticatedUser user) {
        McpSchema.ClientCapabilities caps = exchange.getClientCapabilities();
        if (caps == null || caps.elicitation() == null) return null;
        List<Map<String, Object>> choices = tools.branchChoices(user);
        if (choices.isEmpty()) return null;
        Map<String, Object> schoolId = new java.util.LinkedHashMap<>();
        schoolId.put("type", "string");
        schoolId.put("title", "Branch");
        schoolId.put("oneOf", choices.stream().map(c -> Map.of("const", c.get("schoolId"), "title", String.valueOf(c.get("name")))).toList());
        Map<String, Object> schema = Map.of("type", "object", "properties", Map.of("schoolId", schoolId), "required", List.of("schoolId"));
        try {
            McpSchema.ElicitResult answer = exchange.createElicitation(McpSchema.ElicitRequest.builder("Which branch is this about?", schema).build());
            if (answer == null || answer.action() != McpSchema.ElicitResult.Action.ACCEPT || answer.content() == null) return null;
            Object picked = answer.content().get("schoolId");
            boolean known = picked != null && choices.stream().anyMatch(c -> String.valueOf(c.get("schoolId")).equals(String.valueOf(picked)));
            return known ? String.valueOf(picked) : null;
        } catch (RuntimeException e) {
            log.info("Branch picker not answered: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    static AuthenticatedUser user(McpTransportContext ctx) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if ((auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser)) && ctx != null && ctx.get(AUTH) instanceof Authentication a) {
            auth = a;
        }
        return auth != null && auth.getPrincipal() instanceof AuthenticatedUser u ? u : null;
    }

    private static McpSchema.CallToolResult error(String message) {
        return McpSchema.CallToolResult.builder().addTextContent(message).isError(true).build();
    }
}
