/* Developer cheat switches for the native port.

   The mask lives in the host session (port/compat/not_x86/app.c), beside the
   pads, because the bridge library can only reach the shared object's own
   symbols. The app reads the mask from the session it already shares with the
   host and applies the effects from its own frame, where the game's state is
   reachable. Nothing under src/ changes, so the retail byte matching stays
   intact. */
#ifndef PORT_CHEAT_H
#define PORT_CHEAT_H

enum port_cheat_flag
{
	PORT_CHEAT_HEALTH = 1 << 0,
	PORT_CHEAT_SHIELD = 1 << 1,
	PORT_CHEAT_AMMO = 1 << 2,
	PORT_CHEAT_ONE_HIT = 1 << 3,
	PORT_CHEAT_NOCLIP = 1 << 4,
	PORT_CHEAT_KILL_ALL = 1 << 5,
	PORT_CHEAT_SKIP_LEVEL = 1 << 6,
	PORT_CHEAT_CAMO = 1 << 7
};

#define PORT_CHEAT_ALL 0xffu

#ifdef __cplusplus
extern "C" {
#endif

/* Called once a frame from the Android presentation path (C side): reads the
   mask from the session and hands the changes to the effects. */
void port_cheat_tick(void);

/* The effects themselves, written in C++ so they can call the game. */
void port_cheat_apply(unsigned mask, unsigned turned_on, unsigned turned_off);

/* The automatic full unlock: every profile the port can write is brought up to
   the last campaign map, so every campaign level and every custom game map is
   listed from the first start. Called from port_cheat_tick once a frame, and
   switched from the developer panel. */
void port_autounlock_tick(void);
void port_autounlock_set(int on);
int port_autounlock_state(void);

#ifdef __cplusplus
}
#endif

#endif
