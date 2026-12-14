package com.auction.system.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Tiny builder for Gemini's OpenAPI-style schemas. */
final class Schemas {
    private static final ObjectMapper M = new ObjectMapper();

    private Schemas() {}

    static ObjectNode str(String description) { return M.createObjectNode().put("type", "STRING").put("description", description); }

    static ObjectNode num(String description) { return M.createObjectNode().put("type", "NUMBER").put("description", description); }

    static ObjectNode integer(String description) { return M.createObjectNode().put("type", "INTEGER").put("description", description); }

    static ObjectNode bool(String description) { return M.createObjectNode().put("type", "BOOLEAN").put("description", description); }

    static ObjectNode enumOf(String description, Iterable<String> values) {
        ObjectNode n = str(description);
        ArrayNode e = n.putArray("enum");
        values.forEach(e::add);
        return n;
    }

    static ObjectNode array(ObjectNode items, String description) {
        ObjectNode n = M.createObjectNode().put("type", "ARRAY").put("description", description);
        n.set("items", items);
        return n;
    }

    /** Object schema; pairs of (name, schema). Names prefixed with '?' are optional. */
    static ObjectNode obj(Object... pairs) {
        ObjectNode n = M.createObjectNode().put("type", "OBJECT");
        ObjectNode props = n.putObject("properties");
        ArrayNode req = M.createArrayNode();
        for (int i = 0; i < pairs.length; i += 2) {
            String name = (String) pairs[i];
            boolean optional = name.startsWith("?");
            if (optional) name = name.substring(1);
            props.set(name, (ObjectNode) pairs[i + 1]);
            if (!optional) req.add(name);
        }
        if (!req.isEmpty()) n.set("required", req);
        return n;
    }

    static ObjectNode fn(String name, String description, ObjectNode parameters) {
        ObjectNode f = M.createObjectNode().put("name", name).put("description", description);
        if (parameters != null) f.set("parameters", parameters);
        return f;
    }

    static ArrayNode list(ObjectNode... fns) {
        ArrayNode a = M.createArrayNode();
        for (ObjectNode f : fns) a.add(f);
        return a;
    }
}
