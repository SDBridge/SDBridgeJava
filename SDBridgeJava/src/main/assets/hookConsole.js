;(function(window) {
    if (window.hookConsole) {
        return;
    }
    let serializeObject = function (obj, visited) {
        visited = visited || new WeakSet();

        if (obj === null) {
            return "null";
        }
        if (obj === undefined) {
            return "undefined";
        }
        if (typeof obj === "string") {
            return obj;
        }
        if (typeof obj === "number" || typeof obj === "boolean") {
            return String(obj);
        }
        if (typeof obj === "object" && visited.has(obj)) {
            return "[Circular]";
        }

        try {
            if (obj instanceof Error) {
                return "[Error: " + obj.message + (obj.stack ? "\n" + obj.stack : "") + "]";
            }
            if (obj instanceof Promise) {
                return "[Promise]";
            }
            if (obj instanceof Date) {
                return "[Date: " + obj.toISOString() + "]";
            }
            if (obj instanceof RegExp) {
                return "[RegExp: " + obj.toString() + "]";
            }
            if (typeof obj === "function") {
                return "[Function: " + (obj.name || "anonymous") + "]";
            }
            if (obj instanceof Array) {
                if (typeof obj.length !== "number" || obj.length === 0) {
                    return "[]";
                }
                visited.add(obj);
                let items = [];
                for (let i = 0; i < Math.min(obj.length, 100); i++) {
                    try {
                        items.push(serializeObject(obj[i], visited));
                    } catch (e) {
                        items.push("[Error serializing array item]");
                    }
                }
                if (obj.length > 100) {
                    items.push("... and " + (obj.length - 100) + " more items");
                }
                visited.delete(obj);
                return "[" + items.join(", ") + "]";
            }
            if (obj instanceof Set) {
                let items = [];
                let count = 0;
                for (let item of obj) {
                    if (count++ >= 100) break;
                    items.push(serializeObject(item, visited));
                }
                if (obj.size > 100) {
                    items.push("... and " + (obj.size - 100) + " more items");
                }
                return "[Set: " + items.join(", ") + "]";
            }
            if (obj instanceof Map) {
                let items = [];
                let count = 0;
                for (let [key, value] of obj) {
                    if (count++ >= 100) break;
                    items.push(serializeObject(key, visited) + " => " + serializeObject(value, visited));
                }
                if (obj.size > 100) {
                    items.push("... and " + (obj.size - 100) + " more entries");
                }
                return "[Map: " + items.join(", ") + "]";
            }
            if (obj && obj.nodeType !== undefined) {
                return "[DOMElement: " + (obj.tagName || "Unknown") + "]";
            }
            if (typeof obj === "object") {
                visited.add(obj);
                let pairs = [];
                let keyCount = 0;
                try {
                    let jsonStr = JSON.stringify(obj, function(key, value) {
                        if (typeof value === "function") {
                            return "[Function: " + (value.name || "anonymous") + "]";
                        }
                        if (value instanceof RegExp) {
                            return value.toString();
                        }
                        if (value instanceof Date) {
                            return value.toISOString();
                        }
                        if (value instanceof Error) {
                            return value.toString();
                        }
                        return value;
                    });
                    if (jsonStr && jsonStr.length < 10000) {
                        visited.delete(obj);
                        return jsonStr;
                    }
                } catch (e) {
                }
                for (let key in obj) {
                    if (keyCount++ >= 100) {
                        pairs.push("... and more keys");
                        break;
                    }
                    try {
                        if (obj.hasOwnProperty(key)) {
                            let value = obj[key];
                            let keyStr = String(key);
                            let valueStr = serializeObject(value, visited);
                            pairs.push('"' + keyStr.replace(/"/g, '\\"') + '": ' + valueStr);
                        }
                    } catch (e) {
                        pairs.push('"' + key + '": [Error serializing value]');
                    }
                }
                visited.delete(obj);
                return "{" + pairs.join(", ") + "}";
            }
            return String(obj);
        } catch (e) {
            return "[Error serializing object: " + e.message + "]";
        }
    };

    const consoleLevels = ["log", "info", "warn", "error"];
    const originalConsole = {};
    for (let i = 0; i < consoleLevels.length; i++) {
        const level = consoleLevels[i];
        if (typeof window.console[level] === "function") {
            originalConsole[level] = window.console[level].bind(window.console);
        }
    }
    const originalConsoleLog = originalConsole.log || window.console.log.bind(window.console);

    let sendToNative = function (level, message) {
        try {
            if (window.consolePipe && typeof window.consolePipe.receiveConsole === "function") {
                window.consolePipe.receiveConsole(JSON.stringify({
                    level: level,
                    message: message
                }));
            }
        } catch (e) {
            originalConsoleLog("[Bridge Error]: Failed to send message to native: " + e.message);
        }
    };

    let hookConsoleMethod = function (level) {
        const originalMethod = originalConsole[level];
        if (!originalMethod) {
            return;
        }
        window.console[level] = function() {
            originalMethod.apply(window.console, arguments);
            const parts = [];
            for (let i = 0; i < arguments.length; i++) {
                try {
                    parts.push(serializeObject(arguments[i]));
                } catch (e) {
                    parts.push("[Error serializing console." + level + " argument: " + e.message + "]");
                }
            }
            let serialized = parts.join(" ");
            if (serialized.length > 50000) {
                serialized = serialized.substring(0, 50000) + "... [truncated]";
            }
            sendToNative(level, serialized);
        };
    };

    for (let i = 0; i < consoleLevels.length; i++) {
        hookConsoleMethod(consoleLevels[i]);
    }

    window.hookConsole = 1;
})(window);
