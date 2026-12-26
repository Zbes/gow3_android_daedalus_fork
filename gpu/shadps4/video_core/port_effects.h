// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include <cstdlib>

namespace PortEffects {
// An opt-out only applies to the active Sync2 device. A successful loader
// preflight alone does not guarantee availability of the device commands.
inline bool Allow(bool sync2, const char* name) {
    if (!sync2) return true;
    const char* value = std::getenv(name);
    return !value || value[0] != '0' || value[1] != '\0';
}
inline bool Views(bool sync2) { return Allow(sync2, "GOW3_PORT_VIEWS"); }
inline bool Deferred(bool sync2) { return Allow(sync2, "GOW3_PORT_DEFER"); }
inline bool Vrs(bool sync2) {
    if (!sync2) return true;
    const char* enabled = std::getenv("GOW3_PORT_VRS");
    return enabled && enabled[0] == '1' && !enabled[1];
}
inline unsigned TurnipLevel(bool sync2, unsigned level) {
    return level == 2 && !Allow(sync2, "GOW3_PORT_UBO") ? 1 : level;
}
} // namespace PortEffects
