package com.reality.common.script.javascript;

/** Parse-only validation can never be interpreted as an invocation. */
public enum JavaScriptMode {
    EXECUTE("execute"), SYNTAX_CHECK("syntax-check");
    private final String wireName;
    JavaScriptMode(String wireName){this.wireName=wireName;}
    public String wireName(){return wireName;}
}
