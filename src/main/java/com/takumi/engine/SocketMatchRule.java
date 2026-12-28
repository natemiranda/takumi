package com.takumi.engine;

import com.takumi.domain.Cooler;
import com.takumi.domain.Cpu;
import com.takumi.domain.Motherboard;
import com.takumi.domain.Part;
import com.takumi.domain.Parts;

import java.util.ArrayList;
import java.util.List;

/** The CPU must fit the motherboard socket, and the cooler must mount on that socket. */
public final class SocketMatchRule implements CompatibilityRule {

    @Override
    public List<BuildIssue> check(List<Part> parts) {
        Cpu cpu = Parts.first(parts, Cpu.class);
        Motherboard mb = Parts.first(parts, Motherboard.class);
        Cooler cooler = Parts.first(parts, Cooler.class);
        List<BuildIssue> out = new ArrayList<>();

        if (cpu != null && mb != null && !cpu.socket().equals(mb.socket())) {
            out.add(BuildIssue.of(IssueType.SOCKET_MISMATCH, Severity.BLOCKING, mb, cpu,
                    cpu.name() + " uses socket " + cpu.socket() + ", but " + mb.name()
                            + " has socket " + mb.socket() + "."));
        }

        // The cooler is checked against the CPU when there is one, otherwise against the board.
        Part reference = cpu != null ? cpu : mb;
        if (cooler != null && reference != null) {
            String socket = cpu != null ? cpu.socket() : mb.socket();
            if (!cooler.sockets().contains(socket)) {
                out.add(BuildIssue.of(IssueType.SOCKET_MISMATCH, Severity.BLOCKING, cooler, reference,
                        cooler.name() + " doesn't mount on socket " + socket + ", which "
                                + reference.name() + " uses."));
            }
        }
        return out;
    }
}
