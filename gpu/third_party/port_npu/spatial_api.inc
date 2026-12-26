
// SPDX-License-Identifier: GPL-3.0-or-later
#ifdef __cplusplus
extern "C" {
#endif
// Independent polyphase filter using the same two QNN/Android buffer slots.
WlFsr412Lite *port_sr_create(const WlVkDispatch *vk, const char *dir);
int port_sr_begin(WlFsr412Lite *c, VkCommandBuffer cb, int reset, VkBuffer *write_slot);
int port_sr_record(WlFsr412Lite *c, VkCommandBuffer cb, VkBuffer *read_slot, uint32_t *htp_us);
void port_sr_kick(WlFsr412Lite *c);
void port_lite_timing(WlFsr412Lite *c, int force);
#ifdef __cplusplus
}
#endif
