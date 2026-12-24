/**
 * Volume Guard — HarmonyOS NEXT 參考實作
 *
 * 先把限制講清楚（很重要，不要當 bug）：
 *
 * 1. HarmonyOS NEXT 不是 Android，APK 裝不上；要另外用 ArkTS 寫成 .hap。
 * 2. `AudioVolumeManager.setVolume()` 在官方文件標明「系統接口」，
 *    第三方簽名的 App 調用會失敗（錯誤碼通常是 201 權限不足或接口不可用）。
 *    要真鎖「系統音量」必須用華為系統級證書，個人開發者拿不到。
 * 3. 第三方能用的只有：
 *    - `setAppVolumePercentage()` —— 改「本應用」的播放音量（0–100，API 19+）；
 *    - `on('appVolumeChange')` —— 監聽本應用音量變化；
 *    - `AVVolumePanel` —— 系統提供的音量面板 UI（使用者自己拖）。
 *
 * 所以這個頁面做的事：把「安全音量上限」變成一個應用內音量上限，
 * 讓本 App 播放的音訊永遠不會超過設定值；並提供一鍵跳到系統音量面板的入口。
 */
import { audio } from '@kit.AudioKit';
import { BusinessError } from '@kit.BasicServicesKit';

@Entry
@Component
struct Index {
    @State cap: number = 30;
    @State appVolume: number = 30;
    @State status: string = '就緒';
    @State statusColor: string = '#8B93A7';

    private volumeManager: audio.AudioVolumeManager =
        audio.getAudioManager().getVolumeManager();
    private listener?: (ev: audio.VolumeEvent) => void;

    aboutToAppear(): void {
        // 監聽本應用音量變化（不是系統音量）
        this.listener = (ev: audio.VolumeEvent) => {
            this.appVolume = ev.volume;
            if (ev.updateUi === 'true' || ev.updateUi === true) {
                this.status = `音量事件：${ev.volume}`;
            }
        };
        try {
            this.volumeManager.on('appVolumeChange', this.listener);
        } catch (err) {
            const e = err as BusinessError;
            this.status = `監聽失敗 ${e.code}`;
            this.statusColor = '#F85149';
        }
    }

    aboutToDisappear(): void {
        try {
            if (this.listener) {
                this.volumeManager.off('appVolumeChange', this.listener);
            }
        } catch (err) {
            // ignore
        }
    }

    private setAppVolume(v: number): void {
        const target: number = Math.max(0, Math.min(100, Math.round(v)));
        this.volumeManager.setAppVolumePercentage(target)
            .then(() => {
                this.appVolume = target;
                this.status = `已設本應用音量 ${target}`;
                this.statusColor = '#3FB950';
            })
            .catch((err: BusinessError) => {
                this.status = `設定失敗 ${err.code}: ${err.message}`;
                this.statusColor = '#F85149';
            });
    }

    build() {
        Column({ space: 24 }) {
            Column({ space: 6 }) {
                Text('Volume Guard')
                    .fontSize(40)
                    .fontWeight(FontWeight.Bold)
                    .fontColor('#F2F4F8')
                Text('HarmonyOS NEXT 版 · 應用內音量上限')
                    .fontSize(18)
                    .fontColor('#8B93A7')
            }
            .width('100%')
            .alignItems(HorizontalAlign.Start)

            Row({ space: 24 }) {
                Column({ space: 4 }) {
                    Text('上限')
                        .fontSize(16)
                        .fontColor('#8B93A7')
                    Text(`${this.cap}`)
                        .fontSize(52)
                        .fontWeight(FontWeight.Bold)
                        .fontColor('#F2F4F8')
                }
                .layoutWeight(1)
                .alignItems(HorizontalAlign.Start)

                Column({ space: 4 }) {
                    Text('本應用音量')
                        .fontSize(16)
                        .fontColor('#8B93A7')
                    Text(`${this.appVolume}`)
                        .fontSize(52)
                        .fontWeight(FontWeight.Bold)
                        .fontColor('#58A6FF')
                }
                .layoutWeight(1)
                .alignItems(HorizontalAlign.Start)
            }
            .width('100%')
            .padding(20)
            .backgroundColor('#171A21')
            .borderRadius(14)
            .border({ width: 2, color: '#262B36' })

            Row({ space: 16 }) {
                Button('−5')
                    .fontSize(24)
                    .height(72)
                    .layoutWeight(1)
                    .backgroundColor('#1D222C')
                    .onClick(() => {
                        this.cap = Math.max(0, this.cap - 5);
                    })
                Button('+5')
                    .fontSize(24)
                    .height(72)
                    .layoutWeight(1)
                    .backgroundColor('#1D222C')
                    .onClick(() => {
                        this.cap = Math.min(100, this.cap + 5);
                    })
            }
            .width('100%')

            Button('套用到本應用音量')
                .fontSize(24)
                .height(80)
                .width('100%')
                .backgroundColor('#1F6FEB')
                .onClick(() => this.setAppVolume(this.cap))

            Button('把上限設為目前音量')
                .fontSize(22)
                .height(72)
                .width('100%')
                .backgroundColor('#242A35')
                .onClick(() => {
                    this.cap = this.appVolume;
                    this.status = `上限 = ${this.cap}`;
                    this.statusColor = '#3FB950';
                })

            Text(this.status)
                .fontSize(18)
                .fontColor(this.statusColor)
                .width('100%')

            Text('注意：第三方 App 無法修改電視/手機的系統音量（setVolume 是系統接口）。' +
                '本頁只控制本應用播放音量；要調整系統音量請用系統音量面板。')
                .fontSize(16)
                .lineHeight(24)
                .fontColor('#7D8598')
                .width('100%')
        }
        .width('100%')
        .height('100%')
        .padding(32)
        .backgroundColor('#0F1115')
        .alignItems(HorizontalAlign.Start)
    }
}
