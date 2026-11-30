package com.shiftpay.mvp.service;

import java.util.concurrent.Executor;

/** Dedicated asynchronous boundary for registration verification processing and delivery. */
@FunctionalInterface
public interface RegistrationEmailExecutor extends Executor { }
