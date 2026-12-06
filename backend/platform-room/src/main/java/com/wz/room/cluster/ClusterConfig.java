package com.wz.room.cluster;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
public class ClusterConfig {

    @Bean
    public RedisMessageListenerContainer tableEventContainer(RedisConnectionFactory connectionFactory,
                                                             ClusterEventListener listener) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(listener, new ChannelTopic(ClusterBroadcaster.CHANNEL));
        return container;
    }
}
