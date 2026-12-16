package dev.sypherxn.customenchantments.sim.combat;

/** Duel counts and their probabilities. Draws earn half a win in search. */
public record WinRate(int winsA, int winsB, int draws) {

    public WinRate {
        if (winsA < 0 || winsB < 0 || draws < 0 || (long) winsA + winsB + draws <= 0) {
            throw new IllegalArgumentException("trials must be positive and outcome counts non-negative");
        }
    }

    public long trials() { return (long) winsA + winsB + draws; }
    public double pWinA() { return (double) winsA / trials(); }
    public double pWinB() { return (double) winsB / trials(); }
    public double pDraw() { return (double) draws / trials(); }
    public double scoreA() { return (winsA + 0.5 * draws) / trials(); }
    public double scoreB() { return (winsB + 0.5 * draws) / trials(); }
}
