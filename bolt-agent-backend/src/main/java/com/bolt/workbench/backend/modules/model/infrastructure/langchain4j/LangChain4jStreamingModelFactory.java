package com.bolt.workbench.backend.modules.model.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import dev.langchain4j.model.chat.StreamingChatModel;
import org.springframework.stereotype.Service;

@Service
public class LangChain4jStreamingModelFactory {

    private final ProviderModelFactoryRouter providerModelFactoryRouter;

    public LangChain4jStreamingModelFactory(ProviderModelFactoryRouter providerModelFactoryRouter) {
        this.providerModelFactoryRouter = providerModelFactoryRouter;
    }

    /**
     * 流式模型创建同样只暴露 runtime profile，保证与同步工厂的解析事实一致。
     */
    public StreamingChatModel createStreamingChatModel(ProviderRuntimeProfile runtimeProfile) {
        return providerModelFactoryRouter.createStreamingChatModel(runtimeProfile);
    }
}
