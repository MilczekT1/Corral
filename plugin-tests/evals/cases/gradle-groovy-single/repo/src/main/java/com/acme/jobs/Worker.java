package com.acme.jobs;

public class Worker {

    public Thread start(Runnable job) {
        Thread thread = new Thread(job);
        thread.start();
        return thread;
    }
}
