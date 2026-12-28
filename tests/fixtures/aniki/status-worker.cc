// Qualification-only typed status worker linked to the exact Aniki libaria2.
// No RPC, URL in argv, generic commands, or fallback transport.
#include <aria2/aria2.h>
#include <chrono>
#include <iostream>
#include <map>
#include <string>
#include <vector>

int main(int argc, char **argv) {
    std::map<std::string, std::string> fixed = {
        {"no-conf","true"},{"no-netrc","true"},{"http-no-redirect","true"},
        {"input-file","-"},{"continue","true"},{"auto-save-interval","1"},
        {"file-allocation","none"},{"auto-file-renaming","false"},{"allow-overwrite","false"},
        {"split","1"},{"max-connection-per-server","1"},{"max-concurrent-downloads","1"},
        {"max-tries","3"},{"retry-wait","2"},{"enable-rpc","false"},{"enable-dht","false"},
        {"enable-dht6","false"},{"enable-peer-exchange","false"},{"bt-enable-lpd","false"},
        {"follow-torrent","false"},{"follow-metalink","false"},{"check-certificate","true"},
        {"check-integrity","true"}
    };
    std::map<std::string,std::string> supplied;
    for (int i=1;i<argc;++i) {
        std::string v(argv[i]); auto eq=v.find('=');
        if (v.rfind("--",0)!=0 || eq==std::string::npos || eq<3) return 120;
        auto k=v.substr(2,eq-2), value=v.substr(eq+1);
        auto found=fixed.find(k);
        if (found!=fixed.end()) { if(value!=found->second) return 120; }
        else if(k!="dir" && k!="ca-certificate" && k!="checksum") return 120;
        if (!supplied.emplace(k,value).second) return 120;
    }
    if (supplied.size()!=fixed.size()+3 || !supplied.count("dir") || !supplied.count("ca-certificate") || !supplied.count("checksum")) return 120;
    if(supplied["checksum"].size()!=72 || supplied["checksum"].rfind("sha-256=",0)!=0) return 120;
    char uri[8193], out[40];
    if(!std::cin.getline(uri,sizeof(uri)) || !std::cin.getline(out,sizeof(out)) || std::string(out)!="  out=payload" || std::cin.get()!=EOF) return 120;
    std::string source(uri);
    if(source.rfind("https://",0)!=0 || source.find_first_of("\r\n\t ")!=std::string::npos) return 120;
    supplied.erase("input-file"); // API handles the single already bounded URI.
    aria2::KeyVals options;
    for(const auto &kv:supplied) options.push_back(kv);
    options.emplace_back("quiet","true");
    options.emplace_back("summary-interval","0");
    options.emplace_back("console-log-level","error");
    if(aria2::libraryInit()!=0) return 121;
    aria2::SessionConfig config; // documented native graceful SIGINT lifecycle
    auto *session=aria2::sessionNew(options,config);
    if(!session) { aria2::libraryDeinit(); return 122; }
    if(aria2::getGlobalOption(session,"http-no-redirect")!="true" || aria2::getGlobalOption(session,"enable-rpc")!="false") {
        aria2::sessionFinal(session); aria2::libraryDeinit(); return 123;
    }
    aria2::A2Gid gid;
    if(aria2::addUri(session,&gid,{source},{{"out","payload"}})<0) {
        aria2::sessionFinal(session); aria2::libraryDeinit(); return 124;
    }
    int result; auto last=std::chrono::steady_clock::now()-std::chrono::seconds(1);
    do {
        result=aria2::run(session,aria2::RUN_ONCE);
        auto now=std::chrono::steady_clock::now();
        if(result==0 || now-last>=std::chrono::milliseconds(150)) {
            if(auto *h=aria2::getDownloadHandle(session,gid)) {
                auto done=h->getCompletedLength(), total=h->getTotalLength(); auto speed=h->getDownloadSpeed();
                if(total>0 && done>=0 && done<=total && speed>=0)
                    std::cout << "P " << done << ' ' << total << ' ' << speed << '\n' << std::flush;
                else std::cout << "P 0 0 0\n" << std::flush;
                aria2::deleteDownloadHandle(h);
            } else std::cout << "P 0 0 0\n" << std::flush;
            last=now;
        }
    } while(result==1);
    auto final=aria2::sessionFinal(session); aria2::libraryDeinit();
    return result<0?125:final;
}
