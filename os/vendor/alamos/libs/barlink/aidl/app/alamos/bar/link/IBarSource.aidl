package app.alamos.bar.link;

import app.alamos.bar.link.IBarHost;

oneway interface IBarSource {
    void attach(IBarHost host);
    void detach(IBarHost host);
    void act(int action, long turn);
    void drawn(long turn, long frameNanos);
}
