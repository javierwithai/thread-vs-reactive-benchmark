package org.example.bench.server.webflux;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.reactor.netty.NettyReactiveWebServerFactory;
import org.springframework.boot.reactor.netty.NettyServerCustomizer;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

/**
 * Gives Netty the same limits Tomcat has: at most {@code bench.tomcat-max-connections} open connections and an
 * accept backlog of {@code bench.tomcat-accept-count}. At the limit the server stops accepting, so further
 * connections wait in the operating system's backlog and, once that is full, are not answered.
 */
@Component
class ConnectionLimit implements WebServerFactoryCustomizer<NettyReactiveWebServerFactory> {

    private final int maxConnections;
    private final int backlog;

    ConnectionLimit(@Value("${bench.tomcat-max-connections:10000}") int maxConnections,
                    @Value("${bench.tomcat-accept-count:1000}") int backlog) {
        this.maxConnections = maxConnections;
        this.backlog = backlog;
    }

    @Override
    public void customize(NettyReactiveWebServerFactory factory) {
        Limiter limiter = new Limiter(maxConnections);
        NettyServerCustomizer customizer = server -> server
                .option(ChannelOption.SO_BACKLOG, backlog)
                .doOnBound(bound -> bound.channel().pipeline().addFirst("bench-connection-limit", limiter));
        factory.addServerCustomizers(customizer);
    }

    /** Sits on the listening channel, where every accepted connection passes; runs on its single event loop. */
    @ChannelHandler.Sharable
    static final class Limiter extends ChannelInboundHandlerAdapter {

        private final int max;
        private int open;

        Limiter(int max) { this.max = max; }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            Channel listener = ctx.channel();
            if (msg instanceof Channel child) {
                if (++open >= max) listener.config().setAutoRead(false); // stop accepting
                child.closeFuture().addListener(f -> listener.eventLoop().execute(() -> {
                    if (--open < max && !listener.config().isAutoRead()) listener.config().setAutoRead(true);
                }));
            }
            ctx.fireChannelRead(msg);
        }
    }
}
