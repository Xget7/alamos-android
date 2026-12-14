---
status: proposed
---

# AlamosAgent runs in its own SELinux domain

AlamosAgent runs in the SELinux domain `alamos_agent`, and not in the shared domain `priv_app`.
The domain is an app domain with network access and the handles of the system services that the agent calls.
It is not a member of `priv_app_all`, so it does not get the rules that all privileged apps share.
[agent-selinux-domain.md](../agent-selinux-domain.md) lists each rule with the feature that needs it.

The parts of the decision:

1. The type is private policy of the `system_ext` partition, in `os/vendor/alamos/sepolicy/private`, next to the agent APK.
   No vendor rule names it.
2. One `seapp_contexts` line selects the agent by `seinfo=default`, `isPrivApp=true` and its package name.
3. The app data keeps the type `privapp_data_file` and the MLS level of the user, so the files of the agent keep their label.
4. On `userdebug` and `eng` builds the domain is permissive until the denials of the first phone runs are rules.
   A `user` build enforces it from the start.

We chose this for three reasons.
The agent reads the screen, operates apps, loads web pages and parses model output, so a fault in its process must reach as little of the system as possible.
`priv_app` serves every privileged app, and it gives access that the agent never uses, such as the recovery cache, APEX staging data, perfetto traces and the handles of the camera, DRM and NFC services.
A denial that names `alamos_agent` names the agent, and a new access of the agent is a visible change in one file.

## Considered options

- **Keep the agent in `priv_app`.**
  Rejected: the agent keeps all rules of every privileged app, and a rule for the agent widens all of them.
- **An own domain in `priv_app_all`, through `priv_app_domain`.**
  Rejected: the domain then has the same rules as `priv_app`, and only its name changes.
- **The type in the public policy of `system_ext`.**
  Rejected while no vendor rule needs the agent: a public type is part of the interface to the vendor policy and needs compatibility mapping files.
- **An own data file type.**
  Rejected: `installd`, `vold`, the zygote and other domains then need rules for the new type, and the UID and the MLS level already keep the data of the agent apart from other apps.
- **Start enforcing at once.**
  Rejected: an access that the review missed breaks a feature of the agent on the first run, and a permissive run logs each such access instead.

## Consequences

- The domain gets three rules that `appdomain` gives to all app domains but `priv_app`: read of `/proc/net`, netlink route reads of its own socket, and `ashmem` ioctls.
- Rules that the Qualcomm vendor policy gives to `priv_app`, for the perf HAL and the QSPM HAL, do not apply to the agent.
  If the agent needs a vendor HAL, the type moves to public policy and the rule goes in vendor policy.
- A feature that needs a new kind of access needs a rule in `alamos_agent.te` and a heading in the design document.
- When the agent is signed with a certificate that has its own seinfo, the line does not match, and the agent runs in `priv_app` again.
