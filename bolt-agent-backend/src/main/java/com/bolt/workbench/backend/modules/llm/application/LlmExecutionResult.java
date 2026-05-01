package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.contract.dto.response.CommonResponseMetadataDto;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmExecutionResult {

    private String text;
    private String finishReason;
    private LlmUsage usage;
    private Map<String, Object> providerMetadata;
    private CommonResponseMetadataDto metadata;

    /**
     * 统一将领域执行结果补齐响应元信息，减少应用服务的重复装配代码。
     */
    public static LlmExecutionResult from(LlmTextResult textResult, CommonResponseMetadataDto metadata) {
        if (textResult == null) {
            return new LlmExecutionResult(null, null, null, null, metadata);
        }
        return LlmExecutionResult.builder()
                .text(textResult.getText())
                .finishReason(textResult.getFinishReason())
                .usage(textResult.getUsage())
                .providerMetadata(textResult.getProviderMetadata())
                .metadata(metadata)
                .build();
    }
}
