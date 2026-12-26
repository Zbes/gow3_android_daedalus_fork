
// SPDX-License-Identifier: GPL-3.0-or-later
#ifdef __cplusplus
extern "C" {
#endif
// Independent polyphase filter using the same two QNN/Android buffer slots.
WlFsr412Lite *port_sr_create(const WlVkDispatch *vk, const char *dir);
int port_sr_begin(WlFsr412Lite *c, VkCommandBuffer cb, int reset,
                  VkBuffer *write_slot, VkBuffer *read_slot, uint32_t *htp_us);
void port_sr_submit(WlFsr412Lite *c, VkCommandBuffer cb);
#ifdef __cplusplus
}
#endif
