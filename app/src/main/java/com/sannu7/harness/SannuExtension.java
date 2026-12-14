package com.sannu7.harness;

/** Implemented by dex extensions (extension.dex in an extension zip). */
public interface SannuExtension {
    String run(RuleEngine.Ctx ctx);
}
