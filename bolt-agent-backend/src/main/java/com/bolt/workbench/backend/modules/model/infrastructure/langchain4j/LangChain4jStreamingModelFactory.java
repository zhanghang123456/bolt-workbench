package com.bolt.workbench.backend.modules.model.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import dev.langchain4j.model.chat.StreamingChatModel;
import org.springframework.stereotype.Service;

@Service
public class LangChain4jStreamingModelFactory {

    private final ProviderModelFactoryRouter providerModelFactoryRouter;

    public LangChain4jStreamingModelFactory(ProviderModelFactoryRouter providerModelFactoryRouter) {
        this.providerModelFactoryRouter = providerModelFactoryRouter;
    }

    public StreamingChatModel createStreamingChatModel(ModelSelection selection, ProviderCredentialContext context) {
        return providerModelFactoryRouter.createStreamingChatModel(selection, context);
    }
}
