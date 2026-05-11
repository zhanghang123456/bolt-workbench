package com.bolt.workbench.backend.modules.model.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import dev.langchain4j.model.chat.ChatModel;
import org.springframework.stereotype.Service;

@Service
public class LangChain4jModelFactory {

    private final ProviderModelFactoryRouter providerModelFactoryRouter;

    public LangChain4jModelFactory(ProviderModelFactoryRouter providerModelFactoryRouter) {
        this.providerModelFactoryRouter = providerModelFactoryRouter;
    }

    /**
     * 对外暴露 runtime profile 入口，避免上游再次拆分 provider/endpoint/credential。
     */
    public ChatModel createChatModel(ProviderRuntimeProfile runtimeProfile) {
        return providerModelFactoryRouter.createChatModel(runtimeProfile);
    }
}
