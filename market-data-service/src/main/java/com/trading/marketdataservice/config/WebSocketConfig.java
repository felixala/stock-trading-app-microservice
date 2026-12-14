package com.trading.marketdataservice.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * how it works:
 * 1. Client connects to /ws endppoint
 * 2. Client subscribes to /topic/proces/{symbol}
 * 3. Server publishes price updates to that topic
 * 4. Client receives updated in real time - no polling needed
 *
 * This is exactly how Zerodha / Robinhood / Groww stream real time prices
 * @author felixlaura
 **/

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    public void configureMessageBroker(MessageBrokerRegistry registry) {

        // Topics prefixed with /topic -> broadcast to all subscribers
        registry.enableSimpleBroker("/topic");

        // Application destination prefix
        //Client messages to /app/** are routed to @MessageMapping methods
        registry.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {

        // Websocket endpoint - client connect here
        // SockJS fallback for browsers that don't support WebSocket

        registry.addEndpoint("/ws").setAllowedOrigins("*").withSockJS();
    }

}
