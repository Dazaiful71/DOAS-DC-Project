package com.auction.system.cluster;

import com.auction.system.config.AppProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.UUID;

/** RMI server for this node: exports the ClusterNode contract and dispatches to the coordination services. */
@Slf4j
@Component
public class NodeEndpoint implements ClusterNode {
    private final AppProperties props;
    private final NodeState node;
    private final LamportClock lamport;
    private final ClusterClock clock;
    private final ElectionService election;
    private final TwoPhaseCommitService twoPc;
    private final ClusterEvents events;
    private Registry registry;

    public NodeEndpoint(AppProperties props, NodeState node, LamportClock lamport, ClusterClock clock,
                        @Lazy ElectionService election, @Lazy TwoPhaseCommitService twoPc, ClusterEvents events) {
        this.props = props;
        this.node = node;
        this.lamport = lamport;
        this.clock = clock;
        this.election = election;
        this.twoPc = twoPc;
        this.events = events;
    }

    @PostConstruct
    public void export() throws RemoteException {
        int port = props.node().rmiPort();
        System.setProperty("java.rmi.server.hostname", props.node().host());
        registry = LocateRegistry.createRegistry(port);
        ClusterNode stub = (ClusterNode) UnicastRemoteObject.exportObject(this, port);
        registry.rebind(PeerDirectory.BINDING, stub);
        log.info("RMI endpoint for node {} exported at {}:{}", props.node().id(), props.node().host(), port);
    }

    @PreDestroy
    public void shutdown() {
        try {
            registry.unbind(PeerDirectory.BINDING);
            UnicastRemoteObject.unexportObject(this, true);
        } catch (Exception ignored) {
        }
    }

    private void receive(long ts) throws RemoteException {
        if (node.isFailed()) throw new RemoteException("node " + node.id() + " is down (simulated)");
        lamport.onReceive(ts);
    }

    private Pong pong() {
        return new Pong(node.id(), lamport.tick(), election.epoch(), election.leaderId(), clock.nowMillis(),
                clock.offsetMillis(), node.startedAt(), node.wsSessions(), node.bidsServed());
    }

    @Override public Pong ping(int fromId, long ts, long epoch, int leaderId) throws RemoteException {
        receive(ts);
        return pong();
    }

    @Override public Ack election(int fromId, long ts) throws RemoteException {
        receive(ts);
        return election.onElection(fromId);
    }

    @Override public Ack coordinator(int leaderId, long epoch, long ts) throws RemoteException {
        receive(ts);
        return election.onCoordinator(leaderId, epoch);
    }

    @Override public Ack ringToken(RingToken token) throws RemoteException {
        receive(token.lamport());
        return election.onRingToken(token);
    }

    @Override public Ack ringElected(int electedId, String electionId, long ts) throws RemoteException {
        receive(ts);
        return election.onRingElected(electedId);
    }

    @Override public Pong clockRead(int fromId, long ts) throws RemoteException {
        receive(ts);
        return pong();
    }

    @Override public Ack clockAdjust(int fromId, long deltaMillis, long ts) throws RemoteException {
        receive(ts);
        clock.adjust(deltaMillis);
        return new Ack(node.id(), lamport.tick(), true);
    }

    @Override public Vote prepare(String txId, UUID auctionId, int coordinatorId, long epoch, long ts) throws RemoteException {
        receive(ts);
        return twoPc.prepareLocal(txId, auctionId, coordinatorId, epoch);
    }

    @Override public Ack commit(String txId, long ts) throws RemoteException {
        receive(ts);
        return twoPc.commitLocal(txId);
    }

    @Override public Ack abort(String txId, long ts) throws RemoteException {
        receive(ts);
        return twoPc.abortLocal(txId);
    }

    @Override public Ack simulateFailure(int seconds, long ts) throws RemoteException {
        receive(ts);
        return election.simulateFailure(seconds);
    }
}
