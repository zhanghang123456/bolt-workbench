package com.bolt.workbench.backend.modules.llm.api.mapper;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.llm.api.dto.PromptEnhanceRequestDto;
import com.bolt.workbench.backend.modules.llm.application.PromptEnhanceCommand;
import org.springframework.stereotype.Component;

/**
 * prompt enhancement 新接口只做字段映射，不再复用 legacy EnhancePromptRequestDto。
 */
@Component
public class PromptEnhanceApiMapper {

    /**
     * 请求中的 prompt/provider/model 直接映射到专用命令，避免新接口重新承载退役凭证字段。
     */
    public PromptEnhanceCommand toCommand(PromptEnhanceRequestDto request, RequestContext requestContext) {
        return PromptEnhanceCommand.builder()
                .requestContext(requestContext)
                .prompt(request == null ? null : request.getPrompt())
                .model(request == null ? null : request.getModel())
                .providerName(request == null || request.getProvider() == null ? null : request.getProvider().getName())
                .build();
    }
}
