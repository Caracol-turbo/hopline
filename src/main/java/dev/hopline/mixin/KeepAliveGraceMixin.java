package dev.hopline.mixin;

import dev.hopline.join.TunnelGuests;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
//? if >=1.20.2 {
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
//?} else {
/*import net.minecraft.server.network.ServerGamePacketListenerImpl;
*///?}

/**
 * Vanilla sends a keep-alive every 15 s and disconnects ("Timed out") when the previous one is
 * still unanswered at the next check. On 1.20.1 a joining guest over a relay has several MB of
 * world data ahead of the keep-alive reply on the same ordered stream, so the reply cannot make
 * 30 s. Guests arriving on a loopback address while Hopline is hosting come through our tunnel
 * and get a 60 s grace ({@link TunnelGuests#keepAliveMillis}).
 */
//? if >=1.20.2 {
@Mixin(ServerCommonPacketListenerImpl.class)
//?} else
/*@Mixin(ServerGamePacketListenerImpl.class)*/
public abstract class KeepAliveGraceMixin {

    //? if >=1.20.2 {
    @Shadow
    @Final
    protected Connection connection;

    // ServerCommonPacketListenerImpl.keepConnectionAlive() checks Util.getMillis() - keepAliveTime >= 15000L
    @ModifyConstant(method = "keepConnectionAlive", constant = @Constant(longValue = 15000L))
    private long hopline$longerKeepAlive(long vanilla) {
        return TunnelGuests.keepAliveMillis(connection.getRemoteAddress(), vanilla);
    }
    //?} else {
    /*@Shadow
    @Final
    private Connection connection;

    // ServerGamePacketListenerImpl.tick() checks Util.getMillis() - keepAliveTime >= 15000L
    @ModifyConstant(method = "tick", constant = @Constant(longValue = 15000L))
    private long hopline$longerKeepAlive(long vanilla) {
        return TunnelGuests.keepAliveMillis(connection.getRemoteAddress(), vanilla);
    }
    *///?}
}
