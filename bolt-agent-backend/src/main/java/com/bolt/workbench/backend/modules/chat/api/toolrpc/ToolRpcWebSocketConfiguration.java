package com.bolt.workbench.backend.modules.chat.api.toolrpc;

import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import org.springframework.web.reactive.socket.WebSocketHandler;

@Configuration
public class ToolRpcWebSocketConfiguration {

    @Bean
    public HandlerMapping toolRpcWebSocketHandlerMapping(ToolRpcWebSocketGateway gateway) {
        SimpleUrlHandlerMapping mapping = new SimpleUrlHandlerMapping();
        mapping.setOrder(-1);
        mapping.setUrlMap(Map.<String, WebSocketHandler>of("/api/chat/tool-rpc", gateway));
        return mapping;
    }
}
