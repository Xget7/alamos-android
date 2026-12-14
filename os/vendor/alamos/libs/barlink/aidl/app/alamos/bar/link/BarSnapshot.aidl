package app.alamos.bar.link;

parcelable BarSnapshot {
    long turn;
    int mode;
    int taskStatus;
    int taskDone;
    int taskTotal;
    @nullable String taskLabel;
    boolean paused;
    boolean front;
}
