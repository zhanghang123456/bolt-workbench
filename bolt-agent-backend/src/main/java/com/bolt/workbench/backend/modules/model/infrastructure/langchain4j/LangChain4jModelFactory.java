package com.bolt.workbench.backend.modules.model.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import dev.langchain4j.model.chat.ChatModel;
import org.springframework.stereotype.Service;

@Service
public class LangChain4jModelFactory {

    private final ProviderModelFactoryRouter providerModelFactoryRouter;

    public LangChain4jModelFactory(ProviderModelFactoryRouter providerModelFactoryRouter) {
        this.providerModelFactoryRouter = providerModelFactoryRouter;
    }

    public ChatModel createChatModel(ModelSelection selection, ProviderCredentialContext context) {
        return providerModelFactoryRouter.createChatModel(selection, context);
    }
}
