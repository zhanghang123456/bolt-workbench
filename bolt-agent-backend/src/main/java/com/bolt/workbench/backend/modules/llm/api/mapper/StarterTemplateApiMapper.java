package com.bolt.workbench.backend.modules.llm.api.mapper;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.llm.api.dto.StarterTemplateSelectRequestDto;
import com.bolt.workbench.backend.modules.llm.api.dto.response.StarterTemplateSelectResponseDto;
import com.bolt.workbench.backend.modules.llm.application.StarterTemplateSelectionApplicationService;
import com.bolt.workbench.backend.modules.llm.application.StarterTemplateSelectionCommand;
import org.springframework.stereotype.Component;

/**
 * 把 starter template 请求收口为专用命令与响应 DTO，避免 controller 直接拼装字段。
 */
@Component
public class StarterTemplateApiMapper {

    /**
     * 新接口只透传共享契约字段，provider 为空时交给应用服务走默认 provider。
     */
    public StarterTemplateSelectionCommand toCommand(
            StarterTemplateSelectRequestDto request,
            RequestContext requestContext) {
        return StarterTemplateSelectionCommand.builder()
                .requestContext(requestContext)
                .message(request == null ? null : request.getMessage())
                .model(request == null ? null : request.getModel())
                .providerName(request == null || request.getProvider() == null ? null : request.getProvider().getName())
                .build();
    }

    /**
     * 响应 DTO 固定只输出 template/title，保持与共享契约一致。
     */
    public StarterTemplateSelectResponseDto toResponse(
            StarterTemplateSelectionApplicationService.StarterTemplateSelectionResult result) {
        if (result == null) {
            return new StarterTemplateSelectResponseDto("blank", "");
        }
        return new StarterTemplateSelectResponseDto(result.template(), result.title());
    }
}
