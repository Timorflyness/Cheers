import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 签名信息从本地 keystore/keystore.properties 读取（该文件与 .jks 均不提交到仓库）
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.lihuan.bili"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.lihuan.bili"
        minSdk = 31
        targetSdk = 37
        versionCode = 2772
        versionName = "25.63.110.2"
        vectorDrawables { useSupportLibrary = true }
        // 缂傚倷妞掗崟姗€宕瑰ú顏呭€?SDK 闂?gomobile 缂傚倸鍊搁崐褰掓偋濠婂啠鏋?Go 闂備礁鎲￠崝鏇㈠箠韫囨稒鍋嬮柟鎯板Г閺咁剟鎮橀悙鎻掆挃婵″眰鍔庣槐鎺撳緞婵犲嫅锝夋煟韫囥儳鐣电€殿喗鎮傚畷鐔碱敂閸♀晙绱樺┑?7MB+ 闂?so闂備焦瀵х粙鎴︽嚐椤栨縿浜圭憸鏃堝箖?arm64 闂備胶顭堢换鎰矓鐎靛憡顐介梺顒€绉寸粈宀勬煕濞戝崬澧扮紒澶庡亹缁辨捇宕奸敐搴℃暯缂備焦銇炵欢姘暦?
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    signingConfigs {
        create("release") {
            if (keystoreProps.isNotEmpty()) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile", "keystore/bili.jks"))
                storePassword = keystoreProps.getProperty("storePassword", "")
                keyAlias = keystoreProps.getProperty("keyAlias", "bili")
                keyPassword = keystoreProps.getProperty("keyPassword", "")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystoreProps.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }

    // 闂備胶鎳撻悘姘跺箰閸濄儮鍋撻崹顐嗘垹绮欐径濠庡悑闁搞儯鍔庨悾?lint闂備焦瀵х粙鎺撶┍閾忚宕查柡宥庡幖閻鏌ｅΔ鈧悧濠勮姳濮樿埖鐓曢柨婵嗗暙婵″ジ鏌涢悙宸殶闁逞屽墯缁嬫帡鏁嬮梺闈涙搐閿曪箑危閹邦垼妾紓浣介哺婵惒ntVitalRelease 濠电偞娼欓崥瀣枈瀹ュ棔绻嗛柟闂寸閸戠娀鏌涢弴銊ヤ簽缂佹唻绠撻弻鐔兼煥鐎ｎ剙鈪剁紓鍌氱Т濞差厼鐣烽埄鍐╁缂佸瀵ч濠氭⒑閸涘﹤绗掓俊顐ｇ箞楠炴劙骞樼紒妯轰缓濠殿喗锚閸熷灝鈻?OOM
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    kotlin {
        jvmToolchain(21)
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.kotlin_module",
                "META-INF/DEPENDENCIES"
            )
        }
    }
}

dependencies {
    // 闂備胶顢婇崺鏍偋閻樼粯鍋?Web 闂備浇顫夋禍浠嬪磿鏉堫偁浜规繛鎴欏灪閸?Kotlin 闂佸湱鍘ч悺銊╁箹椤愩倖顫曟繛鍡楃箚閺€锕傛煙闁箑鏋ら柛銊﹀▕閺?F:\workbuddy\douyin-core闂備焦瀵х粙鎴βㄩ埀顒傜磼鏉堛劎绠炵€规洩缍侀、鏃堝川椤撶姴鈧帗绻?API/闂備礁鎲＄敮鎺懳涘┑瀣?闂傚倸顭崜锕傚磻閸岀偛鑸归柕鍫濐槹閸ゅ﹥銇勮箛鎾村櫣濠⒀冪秺閺屻劌鈽夊Ο渚缂備焦顨呴ˇ閬嶅极?UI
    implementation(project(":dycore"))
    // 闂備浇顫夐鏍磻閸屾粎鍗氶柟缁㈠枛缁犮儲銇勯幇闈涘缂佹劖顢meraX 濠碘槅鍋呭妯尖偓姘煎灦閿?+ ML Kit 闂佽崵濮村ú銈呂涘Δ鍛槬闁糕剝顭囬々鑼偓鍏夊亾闁逞屽墮鑿愭い鏇楀亾闁诡垰绉电粭鐔哥節閸曨収妲遍梻浣筋潐椤旀牠宕戦崱娆戠濠㈣泛顑冩禍婊堟煟閵忕姷浠涙い蹇嬪灮閹叉悂鎮ч崼鐔侯槶闂佺粯鐗楃划鎾翠繆鐎涙ɑ濯撮悷娆忓瑜邦垶姊绘笟鍥т簼鐎光偓閹间礁绠哄┑鍌滎焾缁犳娊鏌曟竟顖氭噹閻忥綁姊?
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    // ML Kit 闂備胶鎳撻悘姘跺箲娴ｇ儤宕叉慨妞诲亾鐎殿喖鐖兼俊鐑解€﹂幋鐐电厬 +7MB 濠电偞鍨堕幐濠氬蓟瑜忓▎銏☆槹鎼淬垹鐨?Google Play 闂備礁鎼悧鍡欑矓鐎涙ɑ鍙忛柣鏂垮悑閺咁剟鎮橀悙璺盒撶紒鍌氭喘閺屾盯骞囬浣告濠电姍鈧崑鎾绘⒑闂堚晝绁烽柛鏂跨Т閿曘垽顢橀敍鍕澑闂佸憡渚楅崰妤冪不閹烘鐓ユ繛鎴炵懅閻撲箚ing 闂備礁鎲￠悷顖涚濠靛棴鑰?500KB闂備焦瀵х粙鎴︽儔婵傜绀勯柣锝呯灱閻鏌ゆ慨鎰偓鏇炩枔?
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")

    implementation("androidx.compose.runtime:runtime:1.13.0")
    implementation("androidx.compose.ui:ui:1.13.0")
    implementation("androidx.compose.ui:ui-graphics:1.13.0")
    implementation("androidx.compose.ui:ui-text:1.13.0")
    implementation("androidx.compose.foundation:foundation:1.13.0")
    implementation("androidx.compose.animation:animation:1.13.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")

    implementation("io.github.itoseo:coui:0.0.1-alpha15")
    implementation("io.github.itoseo:coui-icons:0.0.1-alpha15")
    implementation("io.github.kyant0:backdrop:2.0.1")

    implementation("androidx.media3:media3-exoplayer:1.9.0")
    // 闂備礁婀遍搹搴ㄥ储娴犲妫樺ù锝堟绾句粙鏌熼幆褏锛嶉柟鐣屽█閺屻劌鈽夊Ο缁樼潣impleCache闂備焦瀵х粙鎴λ囬幎濮愨偓鍛存晜閼恒儰姘﹀┑鐐叉濮橈箓鍩涢崼銉︾厱鐟滃酣銆冮幇顔筋潟闁谎呯€絫asource 闂傚倷鐒﹁ぐ鍐嫉椤掆偓鍗?CacheDataSource闂備焦瀵х粙鎴︽偩閻槡abase 闂備礁鎼€氱兘宕规导瀛樺仼闁绘绮崕宥夋煕閺囥劌骞栭柛瀣Ф閳?
    implementation("androidx.media3:media3-datasource:1.9.0")
    implementation("androidx.media3:media3-database:1.9.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.9.0")
    implementation("androidx.media3:media3-session:1.9.0")
    implementation("androidx.media3:media3-ui:1.9.0")
    implementation("androidx.media3:media3-common:1.9.0")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.zxing:core:3.5.3")
    // 缂傚倷妞掗崟姗€宕瑰ú顏呭€跺鑸靛姈閸庢銇勯幘璺轰粶闁抽攱妫冮弻銊モ槈濡崵顔攐ngguo闂備焦瀵х粙鎴λ囬棃娑辩劷妞ゅ繐妫岄崑鎾舵喆閸曞棙鍨垮?SDK闂備焦瀵х粙鎺楊敄婵狀參姊?闂備礁鎲＄敮鎺懳涘Δ鍐х剨妞ゆ牜鍋涢惌妤併亜韫囨挸鏆熼柣顓滃€濆鍫曞煛閸屾粍鍣伴梺闈╃悼閸忔ê鐣烽敐澶婂唨闁靛闄勯宥夋⒑?
    // 本地修补版：清零 libgojni.so 内置 medusaDeviceFlags(0x04,0x05)，绕过服务端匿名播放空响应
    implementation(files("libs/openhongguo-0.4.1-patched.aar"))
    // 闂備胶鍎甸弲娑㈡偤閵娾晛绠伴柛妤冨剱閸ゆ洟鏌ｉ悢绋款棆妞ゆ柨閰ｉ弻锟犲醇濠靛熆銏犫攽椤旀儳鏋涚€规洘濞婃俊鎼佸Ψ閵堝洤顦╅梺璇茬箰缁绘垵顫忛崷顓涘亾?brotli 闂備礁鎲￠敋妞ゆ垵娲ㄧ槐鎾村緞鐎ｎ兘鏋栭柣搴秵娴滄粎寰婂ú顏呯叆婵炴垶蓱濡炴姰otover=3闂備焦瀵х粙鎴βㄩ埀顒傜磼鏉堛劎绠橀柡渚囧櫍閺佸倻鎹勯妸褎鍟伴梺鑽ゅ枑閻熻京寰婇崸妤佸亯婵犲﹤鐗嗛梻顖炴煏婵犲繒鐣辨い銈呮噹閳藉骞樺畷鍥嗭紕绱掗崣妯哄祮鐎殿喓鍔戝鐢告偨閻㈠灚鍠掗梻浣告啞鐢顭垮鈧幊妯荤節閸モ晛绁?
    implementation("org.brotli:dec:0.1.2")

}




















































































































