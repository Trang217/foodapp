package com.xinchao.FoodApp.auth_users.controller;

import com.xinchao.FoodApp.auth_users.dtos.ChangePasswordDTO;
import com.xinchao.FoodApp.auth_users.dtos.UserDTO;
import com.xinchao.FoodApp.auth_users.services.UserService;
import com.xinchao.FoodApp.response.Response;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@AllArgsConstructor
@RequestMapping("/api/users")
public class UserController {
    private final UserService userService;

    @GetMapping("/all")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<Response<List<UserDTO>>> getAllUsers(){
        return ResponseEntity.ok(userService.getAllUsers());
    }

    @PutMapping(value = "/update", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Response<?>> updateOwnAccount(@ModelAttribute UserDTO userDTO,
                                                     @RequestPart(value = "imageFile",required = false) MultipartFile imageFile){
        userDTO.setImageFile(imageFile);
        return ResponseEntity.ok(userService.updateOwnAccount(userDTO));
    }

    @GetMapping("/account")
    public ResponseEntity<Response<UserDTO>> getOwnAccountDetails(){
        return ResponseEntity.ok(userService.getOwnAccountDetails());
    }

    @DeleteMapping("/deactivate")
    public ResponseEntity<Response<?>> deactivateOwnAccount(){
        return ResponseEntity.ok(userService.deactivateOwnAccount());
    }

    @PutMapping(value = "/profile-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Response<?>> updateUserImage(@RequestPart(value="imageFile", required = true) MultipartFile imageFile){
        return ResponseEntity.ok(userService.updateUserImage(imageFile));
    }

    @PatchMapping("/change-password")
    public ResponseEntity<Response<?>> changePassword(@Valid @RequestBody ChangePasswordDTO changePasswordDTO){
        return ResponseEntity.ok(userService.changePassword(changePasswordDTO));
    }

    @PatchMapping("/update-account")
    public ResponseEntity<Response<?>> updateAccountPartly(@RequestBody UserDTO userDTO){
        return ResponseEntity.ok(userService.updateAccountInfo(userDTO));
    }
}
