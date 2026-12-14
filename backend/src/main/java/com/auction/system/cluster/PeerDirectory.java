package com.auction.system.cluster;

import com.auction.system.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Lazily resolves and caches RMI stubs for peers; drops a stub after any failure so it is re-resolved. */
@Slf4j
@Component
public class PeerDirectory {
    public static final String BINDING = "doas-node";

    private final List<AppProperties.Peer> peers;
    private final Map<Integer, ClusterNode> stubs = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();

    public PeerDirectory(AppProperties props) {
        this.peers = props.node().peerList();
    }

    public List<AppProperties.Peer> peers() { return peers; }

    public List<Integer> peerIds() { return peers.stream().map(AppProperties.Peer::id).sorted().toList(); }

    @FunctionalInterface
    public interface RemoteCall<T> { T call(ClusterNode node) throws Exception; }

    /** Calls a peer with a hard timeout. Empty result means the peer is unreachable or failed. */
    public <T> Optional<T> call(int peerId, long timeoutMs, RemoteCall<T> fn) {
        Future<T> f = pool.submit(() -> fn.call(stub(peerId)));
        try {
            return Optional.ofNullable(f.get(timeoutMs, TimeUnit.MILLISECONDS));
        } catch (Exception e) {
            f.cancel(true);
            stubs.remove(peerId);
            return Optional.empty();
        }
    }

    private ClusterNode stub(int peerId) throws Exception {
        ClusterNode s = stubs.get(peerId);
        if (s != null) return s;
        AppProperties.Peer p = peers.stream().filter(x -> x.id() == peerId).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown peer " + peerId));
        Registry reg = LocateRegistry.getRegistry(p.host(), p.port());
        s = (ClusterNode) reg.lookup(BINDING);
        stubs.put(peerId, s);
        return s;
    }
}
