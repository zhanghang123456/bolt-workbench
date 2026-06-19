package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

public interface ToolResultIngestor {

    ToolResultIngestResult ingest(ToolRpcFinalCommand command);

    ToolResultIngestResult ingestSynthetic(ToolRpcFinalCommand command);

    ToolResultIngestResult timeout(ToolRpcDispatchedCommand command);

    ToolResultIngestResult disconnect(ToolRpcDispatchedCommand command);
}
