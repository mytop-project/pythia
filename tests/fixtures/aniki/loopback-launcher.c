/* Loopback qualification only. Not a general production launcher. */
#define _GNU_SOURCE
#include "sbx.h"
#include "sbx_contract.h"
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>

static volatile sig_atomic_t child_pid;
static volatile sig_atomic_t pending_stop;
static void forward_stop(int sig) {
    pending_stop = sig;
    if (child_pid > 0) kill((pid_t)child_pid, sig);
}
static int rule(struct sbx_policy *p, const char *path, unsigned mode) {
    int r = sbx_policy_add(p, path, mode);
    if (r) fprintf(stderr, "rule %s: %d\n", path, r);
    return r;
}
int main(int argc, char **argv) {
    /* guard stage CA port maxbytes mode [options: fixed in fixture] */
    if (argc < 6) return 120;
    char *stage = argv[1], *ca = argv[2], *end = NULL;
    long port = strtol(argv[3], &end, 10);
    if (*end || port < 1 || port > 65535) return 120;
    unsigned long cap = strtoul(argv[4], &end, 10);
    if (*end || cap < 1 || cap > 32*1024*1024ul) return 120;
    const char *path = !strcmp(argv[5], "aniki") ? "/lab/installed/bin/aria2c" :
                       !strcmp(argv[5], "status") ? "/tmp/aniki-status-worker" :
                       !strcmp(argv[5], "probe") ? "/lab/guard/probe" : NULL;
    if (!path || strncmp(stage,"/tmp/guard-fixture-",19) || strncmp(ca,"/tmp/guard-fixture-",19)) return 120;
    const char *helper = "/lab/sbx-build/sbx-exec", *child = "/lab/sbx-build/libsbx_child.so";
    struct sbx_policy *p = sbx_policy_new();
    if (!p) return 121;
    const char *read_paths[] = {"/lib", "/lib64", "/usr/lib", "/etc/ld.so.cache", "/etc/localtime", "/etc/ssl/openssl.cnf",
                               "/dev/urandom", "/lab/installed/lib", helper, child, path, ca};
    for (unsigned i=0; i<sizeof(read_paths)/sizeof(*read_paths); i++) {
        if (access(read_paths[i], F_OK)==0 && rule(p, read_paths[i], SBX_READ)) return 122;
    }
    if (rule(p, stage, SBX_READ|SBX_WRITE) || rule(p, "/dev/null", SBX_READ|SBX_WRITE)) return 122;
    char net_rule[100]; snprintf(net_rule,sizeof(net_rule),"allow out tcp 127.0.0.1 port %ld",port);
    if (sbx_policy_net_rule(p,net_rule)) return 123;
    int pair[2]; if(socketpair(AF_UNIX,SOCK_SEQPACKET,0,pair)) return 124;
    if(sbx_broker_start(p,pair[0])) return 124;
    int connection=fcntl(pair[1],F_DUPFD,500); if(connection<0) return 124; close(pair[1]);
    struct sbx_limit limits[]={{RLIMIT_FSIZE,cap}};
    struct sbx_lockdown_options options={.flags=SBX_LOCK_PATHOPS|SBX_LOCK_NET_BROKERED|SBX_LOCK_NET_FILTER,
        .exec_helper=helper,.child_library=child,.limits=limits,.limit_count=1};
    struct sbx_requirements need={.size=sizeof(need),.required=SBX_G_NET_FILTERED};
    struct sbx_report report={.size=sizeof(report)};
    if(sbx_negotiate(NULL,&options,&need,&report)) {fprintf(stderr,"required network guard unavailable\n");return 125;}
    char *env[]={"PATH=/nonexistent","LANG=C","HOME=/nonexistent","LD_LIBRARY_PATH=/lab/installed/lib",NULL};
    argv[5]=(char *)path;
    struct sbx_spawn_spec spec={.path=path,.argv=&argv[5],.envp=env};
    struct sigaction act = {.sa_handler=forward_stop};
    sigemptyset(&act.sa_mask);
    if (sigaction(SIGINT,&act,NULL) || sigaction(SIGTERM,&act,NULL)) return 128;
    pid_t pid=0; int r=sbx_spawn_confined(&spec,connection,&options,&pid);
    if(r || pid<=0){fprintf(stderr,"confined launch failed: %d\n",r);close(connection);return 126;}
    child_pid = (sig_atomic_t)pid;
    if (pending_stop) kill(pid, pending_stop);
    int status;
    while (waitpid(pid,&status,0)<0) { if(errno!=EINTR) return 127; }
    child_pid = 0;
    close(connection);
    return WIFEXITED(status) ? WEXITSTATUS(status) : 128+WTERMSIG(status);
}
