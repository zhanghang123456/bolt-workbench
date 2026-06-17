package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

public interface ToolResultIngestor {

    ToolResultIngestResult ingest(ToolRpcMessages.FinalMessage message);

    ToolResultIngestResult ingestSynthetic(ToolRpcFinalCommand command);

    ToolResultIngestResult timeout(ToolRpcDispatchedCommand command);
}
