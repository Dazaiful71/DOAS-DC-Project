package com.auction.system.cluster;

import java.io.Serializable;
import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;
import java.util.UUID;

/** RMI contract between auction nodes. Every message carries the sender's Lamport timestamp. */
public interface ClusterNode extends Remote {

    record Pong(int nodeId, long lamport, long epoch, int leaderId, long clusterTimeMillis, long clockOffsetMillis,
                long startedAtMillis, int wsSessions, long bidsServed) implements Serializable {}

    record Ack(int nodeId, long lamport, boolean ok) implements Serializable {}

    record RingToken(String electionId, int initiatorId, List<Integer> participants, long lamport) implements Serializable {}

    record Vote(int nodeId, long lamport, boolean yes, String reason) implements Serializable {}

    Pong ping(int fromId, long lamport, long epoch, int leaderId) throws RemoteException;

    /** Bully ELECTION message. A live higher node answers ok=true and takes over the election. */
    Ack election(int fromId, long lamport) throws RemoteException;

    /** COORDINATOR announcement with a monotonically increasing epoch (term). */
    Ack coordinator(int leaderId, long epoch, long lamport) throws RemoteException;

    /** Ring election: pass the token to the next live node. */
    Ack ringToken(RingToken token) throws RemoteException;

    /** Ring election finished: the elected node claims leadership with a fresh epoch. */
    Ack ringElected(int electedId, String electionId, long lamport) throws RemoteException;

    /** Berkeley sync: read this node's cluster time. */
    Pong clockRead(int fromId, long lamport) throws RemoteException;

    /** Berkeley sync: apply an offset correction (milliseconds). */
    Ack clockAdjust(int fromId, long deltaMillis, long lamport) throws RemoteException;

    /** 2PC phase 1 for closing an auction: freeze it locally and vote. */
    Vote prepare(String txId, UUID auctionId, int coordinatorId, long epoch, long lamport) throws RemoteException;

    /** 2PC phase 2. */
    Ack commit(String txId, long lamport) throws RemoteException;

    Ack abort(String txId, long lamport) throws RemoteException;

    /** Fault injection for demos: make this node unresponsive to the cluster for N seconds. */
    Ack simulateFailure(int seconds, long lamport) throws RemoteException;
}
