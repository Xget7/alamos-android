package app.alamos.bar.link;

import android.os.SharedMemory;
import app.alamos.bar.link.BarSnapshot;

oneway interface IBarHost {
    void attached(in SharedMemory level);
    void show(in BarSnapshot snapshot);
}
