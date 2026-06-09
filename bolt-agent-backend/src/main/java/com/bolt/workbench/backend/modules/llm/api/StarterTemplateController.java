package com.bolt.workbench.backend.modules.llm.api;

import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.modules.llm.api.dto.StarterTemplateSelectRequestDto;
import com.bolt.workbench.backend.modules.llm.api.dto.response.StarterTemplateSelectResponseDto;
import com.bolt.workbench.backend.modules.llm.api.mapper.StarterTemplateApiMapper;
import com.bolt.workbench.backend.modules.llm.application.StarterTemplateSelectionApplicationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;

/**
 * 新增 starter template 专用入口，隔离 legacy /api/llmcall 的通用调用协议。
 */
@RestController
@RequestMapping("/api/starter-templates")
@RequiredArgsConstructor
public class StarterTemplateController {

    private final StarterTemplateSelectionApplicationService starterTemplateSelectionApplicationService;
    private final StarterTemplateApiMapper starterTemplateApiMapper;
    private final RequestContextExtractor requestContextExtractor;

    /**
     * 接口只返回结构化模板结果，默认 provider/model 选择交给应用服务处理。
     */
    @PostMapping(path = "/select", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public StarterTemplateSelectResponseDto select(
            @Valid @RequestBody StarterTemplateSelectRequestDto request,
            ServerWebExchange exchange) {
        return starterTemplateApiMapper.toResponse(starterTemplateSelectionApplicationService.select(
                starterTemplateApiMapper.toCommand(request, requestContextExtractor.extract(exchange))));
    }
}
